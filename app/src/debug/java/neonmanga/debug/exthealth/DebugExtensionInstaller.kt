package neonmanga.debug.exthealth

import android.content.Context
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.health.ExtensionHealthStore
import eu.kanade.tachiyomi.extension.health.HealthClassifier
import eu.kanade.tachiyomi.extension.health.HealthKind
import eu.kanade.tachiyomi.extension.health.HealthTarget
import eu.kanade.tachiyomi.source.novel.LnReaderPluginIndexItem
import eu.kanade.tachiyomi.source.novel.NovelStoreCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.domain.extension.model.ContentWarning
import tachiyomi.core.common.util.system.logcat
import java.io.File

/** What the install phase did with one extension. */
@Serializable
data class InstallRecord(
    val kind: String,
    val pkg: String,
    val name: String,
    val lang: String,
    val nsfw: Boolean,
    val version: String,
    val installed: Boolean,
    val error: String? = null,
)

/**
 * Debug only: installs every listed extension privately (no prompt) and KEEPS it installed, resumable. Writes
 * `installs.json`. Already installed ones are skipped. Nothing is ever uninstalled.
 */
class DebugExtensionInstaller(
    private val context: Context,
    private val graph: AppGraph,
    dir: File,
    private val kinds: Set<String>,
    private val only: Set<String>,
    private val limit: Int,
) {
    private val json = Json { prettyPrint = true; encodeDefaults = true }
    private val installsFile = File(dir, "installs.json")
    private val installs = mutableListOf<InstallRecord>().also { list ->
        runCatching { list += json.decodeFromString(ListSerializer(InstallRecord.serializer()), installsFile.readText()) }
    }

    fun reset() {
        installsFile.delete()
        installs.clear()
    }

    /** The install records as test targets, or null when nothing was recorded (then the runner tests what is installed). */
    fun recordedTargets(): List<HealthTarget>? = installs.takeIf { it.isNotEmpty() }?.map {
        HealthTarget(
            it.kind, it.pkg, it.name, it.lang, if (it.nsfw) ContentWarning.NSFW else null, it.version, it.installed, it.error,
        )
    }

    private data class Target(val kind: String, val pkg: String, val name: String, val lang: String, val nsfw: Boolean, val version: String)

    suspend fun run() {
        val store = ExtensionHealthStore.get(context)
        store.updateProgress { it.copy(running = true, phase = "install", finished = 0, total = 0) }
        val targets = mutableListOf<Target>()
        if (HealthKind.MANGA in kinds) {
            refreshManga()
            targets += limited(
                graph.mangaExtensionManager.availableExtensionsFlow.value.distinctBy { it.pkgName }.sortedBy { it.name }
                    .map { Target(HealthKind.MANGA, it.pkgName, it.name, it.lang, it.contentWarning == ContentWarning.NSFW, it.versionName) },
                HealthKind.MANGA,
            )
        }
        if (HealthKind.ANIME in kinds || HealthKind.MOVIES in kinds) {
            refreshAnime()
            val all = graph.animeExtensionManager.availableExtensionsFlow.value.distinctBy { it.pkgName }.sortedBy { it.name }
                .map {
                    val kind = if (HealthClassifier.isMovieExtension(it.pkgName, it.name)) HealthKind.MOVIES else HealthKind.ANIME
                    Target(kind, it.pkgName, it.name, it.lang, it.contentWarning == ContentWarning.NSFW, it.versionName)
                }
            if (HealthKind.ANIME in kinds) targets += limited(all.filter { it.kind == HealthKind.ANIME }, HealthKind.ANIME)
            if (HealthKind.MOVIES in kinds) targets += limited(all.filter { it.kind == HealthKind.MOVIES }, HealthKind.MOVIES)
        }
        if (HealthKind.NOVELS in kinds) {
            targets += limited(
                refreshNovels().sortedBy { it.name }.map { Target(HealthKind.NOVELS, it.id, it.name, it.lang, false, it.version) },
                HealthKind.NOVELS,
            )
        }
        val pending = targets.filter { t -> installs.none { it.kind == t.kind && it.pkg == t.pkg } }
        var finished = 0
        logcat(LogPriority.INFO) { "ExtHealth: install: ${targets.size} chosen, ${pending.size} to do" }
        pending.forEach { t ->
            currentCoroutineContext().ensureActive()
            store.updateProgress { it.copy(finished = finished, total = pending.size, current = "${t.kind} ${t.pkg}") }
            val error = try {
                installOne(t)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                "install: ${e.javaClass.simpleName}: ${e.message}"
            }
            installs += InstallRecord(t.kind, t.pkg, t.name, t.lang, t.nsfw, t.version, error == null, error)
            finished++
            save()
            logcat(LogPriority.INFO) { "ExtHealth: [$finished/${pending.size}] install ${t.kind} ${t.name} (${t.pkg}) -> ${error ?: "ok"}" }
        }
    }

    private fun save() {
        val tmp = File(installsFile.parentFile, "installs.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(InstallRecord.serializer()), installs))
        tmp.renameTo(installsFile)
    }

    /** The first `limit` targets of the kind (0 = all). */
    private fun limited(list: List<Target>, kind: String): List<Target> {
        val chosen = if (only.isNotEmpty()) list.filter { it.pkg in only } else list
        return if (limit > 0) chosen.take(limit) else chosen
    }

    /** Null when the extension is installed (now or before); otherwise why not. Never uninstalls. */
    private suspend fun installOne(t: Target): String? = when (t.kind) {
        HealthKind.MANGA -> {
            val m = graph.mangaExtensionManager
            val present: suspend () -> Boolean = {
                m.getLoadedExtensions().any { it.pkgName == t.pkg } || m.getNotLoadedExtensions().any { it.pkgName == t.pkg }
            }
            if (present()) {
                null
            } else {
                val ext = m.availableExtensionsFlow.value.first { it.pkgName == t.pkg }
                awaitInstall(m.installPrivately(ext)) ?: awaitPresent(present)
            }
        }
        HealthKind.NOVELS -> {
            val store = graph.lnReaderPluginStore
            if (store.pluginsFlow.value.any { it.id == t.pkg }) {
                null
            } else {
                val item = (store.catalogsFlow.value.values.filterIsInstance<NovelStoreCatalog.Loaded>().flatMap { it.plugins })
                    .first { it.id == t.pkg }
                val result = withTimeoutOrNull(INSTALL_TIMEOUT_MS) { store.installPlugin(item) }
                when {
                    result == null -> "install timed out"
                    result.isFailure -> "install: ${result.exceptionOrNull()?.message}"
                    else -> null
                }
            }
        }
        else -> {
            val m = graph.animeExtensionManager
            val present: suspend () -> Boolean = {
                m.getLoadedExtensions().any { it.pkgName == t.pkg } || m.getNotLoadedExtensions().any { it.pkgName == t.pkg }
            }
            if (present()) {
                null
            } else {
                val ext = m.availableExtensionsFlow.value.first { it.pkgName == t.pkg }
                awaitInstall(m.installPrivately(ext)) ?: awaitPresent(present)
            }
        }
    }

    private suspend fun awaitPresent(present: suspend () -> Boolean): String? {
        val ok = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            while (!present()) delay(500)
            true
        }
        return if (ok == true) null else "extension did not show up after install"
    }

    /** Null when installed; otherwise the reason. */
    private suspend fun awaitInstall(steps: Flow<InstallStep>): String? {
        val step = withTimeoutOrNull(INSTALL_TIMEOUT_MS) { steps.first { it.isCompleted() } }
        return when (step) {
            InstallStep.Installed -> null
            null -> "install timed out after ${INSTALL_TIMEOUT_MS / 1000}s"
            is InstallStep.Error -> "install: ${step.message}"
            else -> "install ended as $step"
        }
    }

    private suspend fun refreshManga() {
        runCatching { graph.mangaExtensionManager.findAvailableExtensions() }
        runCatching { graph.mangaExtensionManager.checkForUpdates() }
        // The listing is a lazily shared flow: reading .value without a collector never fills it
        withTimeoutOrNull(60_000L) { graph.mangaExtensionManager.availableExtensionsFlow.first { it.isNotEmpty() } }
    }

    private suspend fun refreshAnime() {
        runCatching { graph.animeExtensionManager.findAvailableExtensions() }
        runCatching { graph.animeExtensionManager.checkForUpdates() }
        withTimeoutOrNull(60_000L) { graph.animeExtensionManager.availableExtensionsFlow.first { it.isNotEmpty() } }
    }

    private suspend fun refreshNovels(): List<LnReaderPluginIndexItem> {
        graph.lnReaderPluginStore.refreshCatalogs()
        return graph.lnReaderPluginStore.catalogsFlow.value.values
            .filterIsInstance<NovelStoreCatalog.Loaded>().flatMap { it.plugins }.distinctBy { it.id }
    }

    private companion object {
        const val INSTALL_TIMEOUT_MS = 180_000L
        const val LOAD_TIMEOUT_MS = 30_000L
    }
}
