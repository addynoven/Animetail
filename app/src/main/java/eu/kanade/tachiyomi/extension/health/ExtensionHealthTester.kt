package eu.kanade.tachiyomi.extension.health

import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import eu.kanade.tachiyomi.source.novel.NovelSource
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.app.di.AppGraph
import tachiyomi.core.common.util.system.logcat
import java.net.URI
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Calls the sources of one installed extension and says how they did. Network calls only (popular, search, details,
 * chapters or episodes, pages or videos, novel text); nothing is installed, changed or driven through the UI.
 */
class ExtensionHealthTester(
    private val context: Context,
    private val graph: AppGraph,
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hostGates = ConcurrentHashMap<String, Semaphore>()

    /** At most [HOST_CAP] sources of the same site are called at the same time. */
    private suspend fun <T> perHost(baseUrl: String?, name: String, block: suspend () -> T): T {
        val host = runCatching { URI(baseUrl.orEmpty()).host }.getOrNull() ?: name
        return hostGates.getOrPut(host) { Semaphore(HOST_CAP) }.withPermit { block() }
    }

    /** [probe]: only the popular call of each source, with the short timeout. Otherwise the whole chain. */
    suspend fun test(target: HealthTarget, probe: Boolean): ExtensionResult {
        val started = System.currentTimeMillis()
        return try {
            testUnguarded(target, probe, started)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "ExtHealth: harness error on ${target.pkg}" }
            result(target, Health.BROKEN, "harness", describe(e), started, emptyList())
        }
    }

    private suspend fun testUnguarded(t: HealthTarget, probe: Boolean, started: Long): ExtensionResult {
        if (!t.installed) return result(t, Health.NOT_LOADABLE, "load", t.installError ?: "not installed", started, emptyList())
        var sources = emptyList<SourceResult>()
        var loadFailure: String? = null
        var skip: String? = null
        when (t.kind) {
            HealthKind.MANGA -> {
                val m = graph.mangaExtensionManager
                val loaded = m.getLoadedExtensions().firstOrNull { it.pkgName == t.pkg }
                val notLoaded = m.getNotLoadedExtensions().firstOrNull { it.pkgName == t.pkg }
                when {
                    loaded != null -> sources = pickSources(loaded.sources.filterIsInstance<CatalogueSource>()) { it.lang }.map { src ->
                        perHost((src as? HttpSource)?.baseUrl, src.name) { testMangaSource(src, probe, CALL_TIMEOUT_MS) }
                    }
                    notLoaded != null -> when (val r = notLoaded.reason) {
                        is MangaExtension.NotLoaded.Reason.Filtered -> skip = FILTERED_MESSAGE
                        is MangaExtension.NotLoaded.Reason.Untrusted -> skip = UNTRUSTED_MESSAGE
                        else -> loadFailure = "not loaded: ${reasonText(r)}"
                    }
                    else -> loadFailure = "not installed any more"
                }
            }
            HealthKind.NOVELS -> {
                val plugin = graph.lnReaderPluginStore.pluginsFlow.value.firstOrNull { it.id == t.pkg }
                if (plugin == null) {
                    loadFailure = "not installed any more"
                } else {
                    sources = listOf(
                        perHost(plugin.site, plugin.name) { testMangaSource(LnReaderNovelSource(plugin, context), probe, NOVEL_TIMEOUT_MS) },
                    )
                }
            }
            else -> {
                val m = graph.animeExtensionManager
                val loaded = m.getLoadedExtensions().firstOrNull { it.pkgName == t.pkg }
                val notLoaded = m.getNotLoadedExtensions().firstOrNull { it.pkgName == t.pkg }
                when {
                    loaded != null -> sources = pickSources(loaded.sources.filterIsInstance<AnimeCatalogueSource>()) { it.lang }.map { src ->
                        perHost((src as? AnimeHttpSource)?.baseUrl, src.name) { testAnimeSource(src, probe, CALL_TIMEOUT_MS) }
                    }
                    notLoaded != null -> when (val r = notLoaded.reason) {
                        is AnimeExtension.NotLoaded.Reason.Filtered -> skip = FILTERED_MESSAGE
                        is AnimeExtension.NotLoaded.Reason.Untrusted -> skip = UNTRUSTED_MESSAGE
                        else -> loadFailure = "not loaded: ${reasonText(r)}"
                    }
                    else -> loadFailure = "not installed any more"
                }
            }
        }
        if (skip != null) return result(t, Health.SKIPPED, null, skip, started, emptyList())
        val health = HealthClassifier.classifyExtension(loadFailure, sources.map { it.health })
        val representative = sources.firstOrNull { it.health == health } ?: sources.firstOrNull()
        return result(
            t, health,
            if (loadFailure != null) "load" else representative?.failingStage,
            loadFailure ?: representative?.error,
            started, sources,
        )
    }

    private fun result(
        t: HealthTarget,
        health: Health,
        stage: String?,
        error: String?,
        started: Long,
        sources: List<SourceResult>,
    ) = ExtensionResult(
        kind = t.kind, pkg = t.pkg, name = t.name, lang = t.lang, nsfw = t.nsfw, version = t.version,
        health = health, failingStage = stage, error = error,
        totalMs = System.currentTimeMillis() - started, testedAt = Instant.now().toString(), sources = sources,
    )

    private fun reasonText(r: Any): String = when (r) {
        is MangaExtension.NotLoaded.Reason.Failed -> r.message
        is AnimeExtension.NotLoaded.Reason.Failed -> r.message
        else -> r.javaClass.simpleName
    }

    // ---- per source calls --------------------------------------------------------------------------------------

    private suspend fun testMangaSource(source: CatalogueSource, probe: Boolean, timeoutMs: Long): SourceResult {
        val t = StageTracker(if (probe) PROBE_TIMEOUT_MS else timeoutMs)
        val popular = t.stage("popular") { source.getPopularManga(1).mangas.also { check(it.isNotEmpty()) { "empty popular list" } } }
            ?: return t.finish(source.name, source.lang)
        if (probe) return t.finish(source.name, source.lang)
        val item: SManga = popular.first()
        t.stage("search") { source.getSearchManga(1, searchWord(item.title), source.getFilterList()) }
            ?: return t.finish(source.name, source.lang)
        // Same entry point the app uses: details and chapters in one getMangaUpdate call, because extensions built
        // against the newer lib implement only that and leave the parse methods unimplemented.
        val update = t.stage("details") {
            source.getMangaUpdate(item, emptyList(), fetchDetails = true, fetchChapters = true)
        } ?: return t.finish(source.name, source.lang)
        val chapters = t.stage("chapters") {
            update.chapters.also { check(it.isNotEmpty()) { "no chapters" } }
        } ?: return t.finish(source.name, source.lang)
        val chapter = chapters.first()
        if (source is NovelSource) {
            t.stage("text") { source.getChapterText(chapter).also { check(it.isNotBlank()) { "empty chapter text" } } }
        } else {
            t.stage("pages") { source.getPageList(chapter).also { check(it.isNotEmpty()) { "no pages" } } }
        }
        return t.finish(source.name, source.lang)
    }

    @Suppress("DEPRECATION")
    private suspend fun testAnimeSource(source: AnimeCatalogueSource, probe: Boolean, timeoutMs: Long): SourceResult {
        val t = StageTracker(if (probe) PROBE_TIMEOUT_MS else timeoutMs)
        val popular = t.stage("popular") { source.getPopularAnime(1).animes.also { check(it.isNotEmpty()) { "empty popular list" } } }
            ?: return t.finish(source.name, source.lang)
        if (probe) return t.finish(source.name, source.lang)
        val item: SAnime = popular.first()
        t.stage("search") { source.getSearchAnime(1, searchWord(item.title), source.getFilterList()) }
            ?: return t.finish(source.name, source.lang)
        val update = t.stage("episodes") {
            source.getAnimeEpisodeUpdate(item, emptyList(), fetchDetails = true, fetchEpisodes = true)
                .also { check(it.episodes.isNotEmpty()) { "no episodes" } }
        } ?: return t.finish(source.name, source.lang)
        val episode = update.episodes.first()
        t.stage("videos") {
            val hosters = source.getHosterList(episode)
            val videos = if (hosters.isNotEmpty()) {
                hosters.take(3).firstNotNullOfOrNull { h ->
                    (h.videoList ?: runCatching { source.getVideoList(h) }.getOrNull()).orEmpty().takeIf { it.isNotEmpty() }
                }.orEmpty()
            } else {
                source.getVideoList(episode)
            }
            check(videos.isNotEmpty()) { "no videos (${hosters.size} hosters)" }
            videos
        }
        return t.finish(source.name, source.lang)
    }

    /** At most [MAX_SOURCES] sources per extension: English first, then the first ones listed. */
    private fun <T> pickSources(all: List<T>, lang: (T) -> String): List<T> =
        (all.filter { lang(it) == "en" } + all.filter { lang(it) != "en" }).take(MAX_SOURCES)

    private fun searchWord(title: String?): String =
        title?.split(' ')?.firstOrNull { it.length >= 3 }?.take(12) ?: "love"

    /** Runs the calls of one source and records them with timing and the error that stopped them. */
    private inner class StageTracker(private val timeoutMs: Long) {
        private val stages = mutableListOf<StageResult>()

        suspend fun <T> stage(name: String, block: suspend () -> T): T? {
            val started = System.currentTimeMillis()
            val job = ioScope.async { block() }
            var error: String? = null
            var value: T? = null
            try {
                val finished = withTimeoutOrNull(timeoutMs) { runCatching { job.await() } }
                if (finished == null) {
                    job.cancel()
                    error = "timeout after ${timeoutMs / 1000}s"
                } else {
                    finished.onSuccess { value = it }.onFailure { error = describe(it) }
                }
            } catch (e: CancellationException) {
                job.cancel()
                throw e
            }
            stages += StageResult(name, error == null, System.currentTimeMillis() - started, error)
            return value
        }

        fun finish(source: String, lang: String): SourceResult {
            val failed = stages.firstOrNull { !it.ok }
            return SourceResult(source, lang, HealthClassifier.classifySource(stages), failed?.stage, failed?.error, stages.toList())
        }
    }

    companion object {
        const val PROBE_TIMEOUT_MS = 15_000L
        const val CALL_TIMEOUT_MS = 20_000L
        const val NOVEL_TIMEOUT_MS = 60_000L
        const val HOST_CAP = 2
        const val MAX_SOURCES = 2
        private const val FILTERED_MESSAGE = "Skipped: hidden by your content settings"
        private const val UNTRUSTED_MESSAGE = "Skipped: the extension isn't trusted yet"

        fun describe(e: Throwable): String {
            val root = generateSequence(e) { it.cause }.last()
            val head = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            return (if (root !== e) "$head <- ${root.javaClass.simpleName}: ${root.message.orEmpty()}" else head).take(400)
        }
    }
}

