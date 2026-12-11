package eu.kanade.tachiyomi.extension.health

import android.app.ActivityManager
import android.content.Context
import eu.kanade.tachiyomi.util.system.isConnectedToWifi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import mihon.app.di.AppGraph
import tachiyomi.core.common.util.system.logcat
import java.time.Instant
import java.util.Collections

/**
 * Tests the installed extensions in two passes and saves each verdict as soon as it is known, so a cancelled or killed
 * run loses nothing and the next run picks up where it stopped.
 *  1. probe: only the popular call, [ExtensionHealthTester.PROBE_TIMEOUT_MS]. Dead, blocked and unreachable ones end here.
 *  2. full: the whole chain, only for the ones that answered.
 * Never installs, updates or removes anything.
 */
class ExtensionHealthRunner(
    private val context: Context,
    private val graph: AppGraph,
    private val store: ExtensionHealthStore,
    private val config: RunConfig,
) {
    private val tester = ExtensionHealthTester(context, graph)
    private val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)

    @Volatile private var finished = 0

    @Volatile private var total = 0

    suspend fun run() {
        store.updateProgress { RunProgress(running = true, phase = "preparing") }
        try {
            runPasses()
            store.updateProgress { it.copy(running = false, phase = "done", current = null, interrupted = false) }
        } catch (e: CancellationException) {
            store.updateProgress { it.copy(running = false, phase = "cancelled", current = null, interrupted = true) }
            throw e
        } finally {
            store.flush()
        }
    }

    private suspend fun runPasses() {
        val enabled = graph.sourcePreferences.enabledContentWarnings.get()
        val all = config.targets ?: ExtensionHealthDiscovery.installed(graph)
        val chosen = HealthPlanner.select(all, config)
        val pending = HealthPlanner.pending(chosen, store.results.value, config.retest)
        total = pending.size
        finished = 0
        log("run: ${chosen.size} chosen, ${pending.size} to test, concurrency ${config.concurrency}")

        // Filtered content needs no network: decided up front
        val (skipped, toTest) = pending.partition {
            HealthPlanner.skipReason(it.warning, enabled, config.ignoreContentWarnings) != null
        }
        skipped.forEach { t ->
            val reason = HealthPlanner.skipReason(t.warning, enabled, config.ignoreContentWarnings)
            commit(
                ExtensionResult(
                    t.kind, t.pkg, t.name, t.lang, t.nsfw, t.version, Health.SKIPPED, null, reason, 0, Instant.now().toString(),
                ),
            )
        }

        val gate = Semaphore(config.concurrency.coerceAtLeast(1))
        val survivors = Collections.synchronizedList(mutableListOf<HealthTarget>())
        store.updateProgress { it.copy(phase = "probe", finished = finished, total = total) }
        coroutineScope {
            toTest.map { t ->
                async {
                    gate.withPermit {
                        val res = testWithGuards(t, probe = true)
                        if (res.health == Health.WORKING) survivors += t else commit(res)
                    }
                }
            }.awaitAll()
        }
        log("probe done: ${survivors.size} of ${toTest.size} answered popular")

        store.updateProgress { it.copy(phase = "full") }
        coroutineScope {
            survivors.map { t ->
                async { gate.withPermit { commit(testWithGuards(t, probe = false)) } }
            }.awaitAll()
        }
    }

    /**
     * Waits for Wi-Fi (when asked) and for memory, runs the test, and redoes it when the network went away meanwhile so a
     * dropped connection isn't recorded as a broken extension.
     */
    private suspend fun testWithGuards(t: HealthTarget, probe: Boolean): ExtensionResult {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            awaitNetwork()
            awaitMemory()
            store.updateProgress { it.copy(current = t.name) }
            val res = tester.test(t, probe)
            if (res.health == Health.WORKING || res.health == Health.SKIPPED || networkOk() || ++attempt >= MAX_NETWORK_RETRIES) return res
        }
    }

    private fun networkOk(): Boolean {
        if (config.wifiOnly && !context.isConnectedToWifi()) return false
        val net = connectivity.activeNetwork ?: return false
        return connectivity.getNetworkCapabilities(net)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private suspend fun awaitNetwork() {
        if (networkOk()) return
        val phase = store.progress.value.phase
        store.updateProgress { it.copy(phase = WAITING_NETWORK) }
        while (!networkOk()) delay(NETWORK_POLL_MS)
        store.updateProgress { it.copy(phase = phase) }
    }

    /** Holds back new work while the heap is nearly full, so many extensions can't push the app into an out-of-memory crash. */
    private suspend fun awaitMemory() {
        var waited = 0
        while (heapUsedFraction() > HEAP_LIMIT && waited < MAX_MEMORY_WAITS) {
            if (waited == 0) System.gc()
            delay(MEMORY_WAIT_MS)
            waited++
        }
    }

    private fun heapUsedFraction(): Double {
        val rt = Runtime.getRuntime()
        return (rt.totalMemory() - rt.freeMemory()).toDouble() / rt.maxMemory()
    }

    private fun commit(result: ExtensionResult) {
        store.put(result)
        val n = synchronized(this) { ++finished }
        store.updateProgress { it.copy(finished = n, total = total) }
        log("[$n/$total] ${result.kind} ${result.name} (${result.pkg}) -> ${result.health} ${result.failingStage.orEmpty()} ${result.error.orEmpty().take(120)}")
    }

    private fun log(msg: String) = logcat(LogPriority.INFO) { "ExtHealth: $msg" }

    companion object {
        private const val WAITING_NETWORK = "waiting-wifi"
        private const val NETWORK_POLL_MS = 5_000L
        private const val MAX_NETWORK_RETRIES = 3
        private const val HEAP_LIMIT = 0.8
        private const val MEMORY_WAIT_MS = 2_000L
        private const val MAX_MEMORY_WAITS = 10

        /**
         * Extensions tested at once: 2 on a low-memory device, 4 on phones, 6 on tablets with a big heap.
         * The user's setting wins when it is above 0.
         */
        fun defaultConcurrency(context: Context): Int {
            val am = context.getSystemService(ActivityManager::class.java)
            val tablet = context.resources.configuration.smallestScreenWidthDp >= 600
            return when {
                am.isLowRamDevice || am.memoryClass < 192 -> 2
                tablet && am.memoryClass >= 384 -> 6
                else -> 4
            }
        }

        const val MAX_CONCURRENCY = 8
    }
}

/** What is installed right now, as test targets. Cheap: reads the managers' in-memory lists. */
object ExtensionHealthDiscovery {

    suspend fun installed(graph: AppGraph): List<HealthTarget> {
        val out = mutableListOf<HealthTarget>()
        graph.mangaExtensionManager.getLoadedExtensions().forEach {
            out += HealthTarget(HealthKind.MANGA, it.pkgName, it.name, it.lang, it.contentWarning, it.versionName)
        }
        graph.mangaExtensionManager.getNotLoadedExtensions().forEach {
            out += HealthTarget(HealthKind.MANGA, it.pkgName, it.name, it.lang.orEmpty(), it.contentWarning, it.versionName)
        }
        graph.animeExtensionManager.getLoadedExtensions().forEach {
            out += HealthTarget(animeKind(it.pkgName, it.name), it.pkgName, it.name, it.lang, it.contentWarning, it.versionName)
        }
        graph.animeExtensionManager.getNotLoadedExtensions().forEach {
            out += HealthTarget(animeKind(it.pkgName, it.name), it.pkgName, it.name, it.lang.orEmpty(), it.contentWarning, it.versionName)
        }
        graph.lnReaderPluginStore.pluginsFlow.value.forEach {
            out += HealthTarget(HealthKind.NOVELS, it.id, it.name, it.lang, null, it.version)
        }
        return out
    }

    private fun animeKind(pkg: String, name: String) =
        if (HealthClassifier.isMovieExtension(pkg, name)) HealthKind.MOVIES else HealthKind.ANIME
}
