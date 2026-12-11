package neonmanga.debug.exthealth

import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import eu.kanade.tachiyomi.source.novel.LnReaderPluginIndexItem
import eu.kanade.tachiyomi.source.novel.NovelSource
import eu.kanade.tachiyomi.source.novel.NovelStoreCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.domain.extension.model.ContentWarning
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.time.Instant

data class RunConfig(
    val kinds: Set<String> = ALL_KINDS,
    /** Extensions to handle per kind; 0 means all of them. */
    val limit: Int = 0,
    /** Ignore state saved by an earlier run. */
    val reset: Boolean = false,
    /** "install" (install all, keep them), "test" (test what is installed) or "all" (install, then test). */
    val mode: String = "all",
    /** Package names (novel plugin ids) to handle; empty means no filter. */
    val only: Set<String> = emptySet(),
) {
    companion object {
        val ALL_KINDS = setOf("manga", "anime", "movies", "novels")
    }
}

/** What the install phase did with one extension. */
@kotlinx.serialization.Serializable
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
 * Two phases, both resumable, files in `<externalFilesDir>/ext-health/`:
 *  - install: installs every listed extension privately (no prompt) and KEEPS it installed. Writes `installs.json`.
 *    Already installed ones are skipped. Nothing is ever uninstalled.
 *  - test: calls the sources of what the install phase recorded (or, with no `installs.json`, everything installed)
 *    and writes a verdict per extension to `results.json`. Never installs anything.
 * `status.json` carries progress and `"state":"done"` when the requested phases are finished.
 */
class ExtensionHealthRunner(
    private val context: Context,
    private val graph: AppGraph,
    private val config: RunConfig,
) {
    private val json = Json { prettyPrint = true; encodeDefaults = true }
    private val dir = File(context.getExternalFilesDir(null), "ext-health").also { it.mkdirs() }
    private val resultsFile = File(dir, "results.json")
    private val installsFile = File(dir, "installs.json")
    private val statusFile = File(dir, "status.json")
    private val results = mutableListOf<ExtensionResult>()
    private val installs = mutableListOf<InstallRecord>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var total = 0
    private var finished = 0
    private var phase = "prepare"

    suspend fun run() {
        log("start mode=${config.mode} kinds=${config.kinds} limit=${config.limit} reset=${config.reset}")
        if (config.reset) {
            resultsFile.delete()
            installsFile.delete()
        }
        runCatching { results += json.decodeFromString(ListSerializer(ExtensionResult.serializer()), resultsFile.readText()) }
        runCatching { installs += json.decodeFromString(ListSerializer(InstallRecord.serializer()), installsFile.readText()) }
        writeStatus("running", "preparing")
        // Load every extension whatever its content warning, including the NSFW ones
        graph.sourcePreferences.enabledContentWarnings.set(ContentWarning.entries.toSet())
        graph.sourcePreferences.applyContentWarningsToInstalled.set(false)

        if (config.mode == "install" || config.mode == "all") installPhase()
        if (config.mode == "test" || config.mode == "all") testPhase()
        writeStatus("done", null)
        log("done: ${installs.size} installs, ${results.size} results")
    }

    // ---- install phase -----------------------------------------------------------------------------------------

    private data class Target(val kind: String, val pkg: String, val name: String, val lang: String, val nsfw: Boolean, val version: String)

    private suspend fun installPhase() {
        phase = "install"
        val wantMovies = "movies" in config.kinds
        val wantAnime = "anime" in config.kinds
        val targets = mutableListOf<Target>()
        if ("manga" in config.kinds) {
            refreshManga()
            targets += limited(
                graph.mangaExtensionManager.availableExtensionsFlow.value.distinctBy { it.pkgName }.sortedBy { it.name }
                    .map { Target("manga", it.pkgName, it.name, it.lang, it.contentWarning == ContentWarning.NSFW, it.versionName) },
                "manga",
            )
        }
        if (wantAnime || wantMovies) {
            refreshAnime()
            val all = graph.animeExtensionManager.availableExtensionsFlow.value.distinctBy { it.pkgName }.sortedBy { it.name }
                .map {
                    val kind = if (HealthClassifier.isMovieExtension(it.pkgName, it.name)) "movies" else "anime"
                    Target(kind, it.pkgName, it.name, it.lang, it.contentWarning == ContentWarning.NSFW, it.versionName)
                }
            if (wantAnime) targets += limited(all.filter { it.kind == "anime" }, "anime")
            if (wantMovies) targets += limited(all.filter { it.kind == "movies" }, "movies")
        }
        if ("novels" in config.kinds) {
            targets += limited(
                refreshNovels().sortedBy { it.name }.map { Target("novels", it.id, it.name, it.lang, false, it.version) },
                "novels",
            )
        }
        // limit counts everything chosen so far for the kind, so a repeated shortlist run picks the same ones
        val pending = targets.filter { t -> installs.none { it.kind == t.kind && it.pkg == t.pkg } }
        total = pending.size
        finished = 0
        log("install: ${targets.size} chosen, ${pending.size} to do")
        pending.forEach { t ->
            currentCoroutineContext().ensureActive()
            writeStatus("running", "install ${t.kind} ${t.pkg}")
            val error = try {
                installOne(t)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                "install: ${describe(e)}"
            }
            installs += InstallRecord(t.kind, t.pkg, t.name, t.lang, t.nsfw, t.version, error == null, error)
            finished++
            saveInstalls()
            log("[$finished/$total] install ${t.kind} ${t.name} (${t.pkg}) -> ${error ?: "ok"}")
        }
    }

    /** The first `limit` targets of the kind (0 = all). */
    private fun limited(list: List<Target>, kind: String): List<Target> {
        val chosen = if (config.only.isNotEmpty()) list.filter { it.pkg in config.only } else list
        return if (config.limit > 0) chosen.take(config.limit) else chosen
    }

    /** Null when the extension is installed (now or before); otherwise why not. Never uninstalls. */
    private suspend fun installOne(t: Target): String? = when (t.kind) {
        "manga" -> {
            val m = graph.mangaExtensionManager
            val present: suspend () -> Boolean = { m.getLoadedExtensions().any { it.pkgName == t.pkg } || m.getNotLoadedExtensions().any { it.pkgName == t.pkg } }
            if (present()) {
                null
            } else {
                val ext = m.availableExtensionsFlow.value.first { it.pkgName == t.pkg }
                awaitInstall(m.installPrivately(ext)) ?: awaitPresent(present)
            }
        }
        "novels" -> {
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
            val present: suspend () -> Boolean = { m.getLoadedExtensions().any { it.pkgName == t.pkg } || m.getNotLoadedExtensions().any { it.pkgName == t.pkg } }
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

    // ---- test phase --------------------------------------------------------------------------------------------

    private suspend fun testPhase() {
        phase = "test"
        // What to test: the install phase's records, or everything installed when there are none
        val records = if (installs.isNotEmpty()) installs.toList() else discoverInstalled()
        val chosen = records.filter { it.kind in config.kinds && (config.only.isEmpty() || it.pkg in config.only) }
        val pending = chosen.filter { r -> results.none { it.kind == r.kind && it.pkg == r.pkg } }
        total = pending.size
        finished = 0
        log("test: ${chosen.size} installed, ${pending.size} to test")
        pending.forEach { r ->
            currentCoroutineContext().ensureActive()
            record(r.kind, r.pkg) { testRecord(r) }
        }
    }

    private suspend fun discoverInstalled(): List<InstallRecord> {
        val out = mutableListOf<InstallRecord>()
        graph.mangaExtensionManager.getLoadedExtensions().forEach { out += InstallRecord("manga", it.pkgName, it.name, it.lang, it.contentWarning == ContentWarning.NSFW, it.versionName, true) }
        graph.mangaExtensionManager.getNotLoadedExtensions().forEach { out += InstallRecord("manga", it.pkgName, it.name, it.lang.orEmpty(), it.contentWarning == ContentWarning.NSFW, it.versionName, true) }
        (graph.animeExtensionManager.getLoadedExtensions().map { Triple(it.pkgName, it.name, it) }).forEach { (pkg, name, e) ->
            out += InstallRecord(if (HealthClassifier.isMovieExtension(pkg, name)) "movies" else "anime", pkg, name, e.lang, e.contentWarning == ContentWarning.NSFW, e.versionName, true)
        }
        graph.animeExtensionManager.getNotLoadedExtensions().forEach {
            out += InstallRecord(if (HealthClassifier.isMovieExtension(it.pkgName, it.name)) "movies" else "anime", it.pkgName, it.name, it.lang.orEmpty(), it.contentWarning == ContentWarning.NSFW, it.versionName, true)
        }
        graph.lnReaderPluginStore.pluginsFlow.value.forEach { out += InstallRecord("novels", it.id, it.name, it.lang, false, it.version, true) }
        return out
    }

    private suspend fun record(kind: String, pkg: String, test: suspend () -> ExtensionResult) {
        writeStatus("running", "test $kind $pkg")
        val started = System.currentTimeMillis()
        val result = try {
            test()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "ExtHealth: harness error on $pkg" }
            ExtensionResult(
                kind, pkg, pkg, "", false, "", Health.BROKEN, "harness", describe(e),
                System.currentTimeMillis() - started, Instant.now().toString(),
            )
        }
        results.removeAll { it.kind == kind && it.pkg == pkg }
        results += result
        finished++
        saveResults()
        log("[$finished/$total] test $kind ${result.name} (${result.pkg}) -> ${result.health} ${result.failingStage.orEmpty()} ${result.error.orEmpty().take(120)}")
    }

    private suspend fun testRecord(r: InstallRecord): ExtensionResult {
        val started = System.currentTimeMillis()
        var loadFailure: String? = if (r.installed) null else (r.error ?: "not installed")
        var sources = emptyList<SourceResult>()
        if (loadFailure == null) {
            when (r.kind) {
                "manga" -> {
                    val m = graph.mangaExtensionManager
                    val loaded = m.getLoadedExtensions().firstOrNull { it.pkgName == r.pkg }
                    val notLoaded = m.getNotLoadedExtensions().firstOrNull { it.pkgName == r.pkg }
                    when {
                        loaded != null -> sources = pickSources(loaded.sources.filterIsInstance<CatalogueSource>()) { it.lang }.map { testMangaSource(it) }
                        notLoaded != null -> loadFailure = "not loaded: ${notLoaded.reason}"
                        else -> loadFailure = "not installed any more"
                    }
                }
                "novels" -> {
                    val plugin = graph.lnReaderPluginStore.pluginsFlow.value.firstOrNull { it.id == r.pkg }
                    if (plugin == null) loadFailure = "not installed any more" else sources = listOf(testMangaSource(LnReaderNovelSource(plugin, context)))
                }
                else -> {
                    val m = graph.animeExtensionManager
                    val loaded = m.getLoadedExtensions().firstOrNull { it.pkgName == r.pkg }
                    val notLoaded = m.getNotLoadedExtensions().firstOrNull { it.pkgName == r.pkg }
                    when {
                        loaded != null -> sources = pickSources(loaded.sources.filterIsInstance<AnimeCatalogueSource>()) { it.lang }.map { testAnimeSource(it) }
                        notLoaded != null -> loadFailure = "not loaded: ${notLoaded.reason}"
                        else -> loadFailure = "not installed any more"
                    }
                }
            }
        }
        return buildResult(r.kind, r.pkg, r.name, r.lang, if (r.nsfw) ContentWarning.NSFW else null, r.version, started, loadFailure, sources)
    }

    // ---- per source calls --------------------------------------------------------------------------------------

    private suspend fun testMangaSource(source: CatalogueSource): SourceResult {
        val t = StageTracker()
        val popular = t.stage("popular") { source.getPopularManga(1).mangas.also { check(it.isNotEmpty()) { "empty popular list" } } }
        val item: SManga? = popular?.first()
        t.stage("search") { source.getSearchManga(1, searchWord(item?.title), source.getFilterList()) }
        if (item != null) {
            t.stage("details") { source.getMangaDetails(item) }
            val chapters = t.stage("chapters") {
                source.getChapterList(item).also { check(it.isNotEmpty()) { "no chapters" } }
            }
            val chapter = chapters?.firstOrNull()
            if (chapter != null) {
                if (source is NovelSource) {
                    t.stage("text") { source.getChapterText(chapter).also { check(it.isNotBlank()) { "empty chapter text" } } }
                } else {
                    t.stage("pages") { source.getPageList(chapter).also { check(it.isNotEmpty()) { "no pages" } } }
                }
            }
        }
        return t.finish(source.name, source.lang)
    }

    @Suppress("DEPRECATION")
    private suspend fun testAnimeSource(source: AnimeCatalogueSource): SourceResult {
        val t = StageTracker()
        val popular = t.stage("popular") { source.getPopularAnime(1).animes.also { check(it.isNotEmpty()) { "empty popular list" } } }
        val item: SAnime? = popular?.first()
        t.stage("search") { source.getSearchAnime(1, searchWord(item?.title), source.getFilterList()) }
        if (item != null) {
            val update = t.stage("episodes") {
                source.getAnimeEpisodeUpdate(item, emptyList(), fetchDetails = true, fetchEpisodes = true)
                    .also { check(it.episodes.isNotEmpty()) { "no episodes" } }
            }
            val episode = update?.episodes?.firstOrNull()
            if (episode != null) {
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
            }
        }
        return t.finish(source.name, source.lang)
    }

    // ---- shared ------------------------------------------------------------------------------------------------

    private fun buildResult(
        kind: String, pkg: String, name: String, lang: String, warning: ContentWarning?, version: String,
        started: Long, loadFailure: String?, sources: List<SourceResult>,
    ): ExtensionResult {
        val health = HealthClassifier.classifyExtension(loadFailure, sources.map { it.health })
        val representative = sources.firstOrNull { it.health == health } ?: sources.firstOrNull()
        return ExtensionResult(
            kind = kind, pkg = pkg, name = name, lang = lang, nsfw = warning == ContentWarning.NSFW, version = version,
            health = health,
            failingStage = if (loadFailure != null) "load" else representative?.failingStage,
            error = loadFailure ?: representative?.error,
            totalMs = System.currentTimeMillis() - started,
            testedAt = Instant.now().toString(),
            sources = sources,
        )
    }

    /** At most [MAX_SOURCES] sources per extension: English first, then the first ones listed. */
    private fun <T> pickSources(all: List<T>, lang: (T) -> String): List<T> =
        (all.filter { lang(it) == "en" } + all.filter { lang(it) != "en" }).take(MAX_SOURCES)

    private fun searchWord(title: String?): String =
        title?.split(' ')?.firstOrNull { it.length >= 3 }?.take(12) ?: "love"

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

    /** Runs the calls of one source and records them with timing and the error that stopped them. */
    private inner class StageTracker {
        private val stages = mutableListOf<StageResult>()

        suspend fun <T> stage(name: String, block: suspend () -> T): T? {
            val started = System.currentTimeMillis()
            val job = ioScope.async { block() }
            var error: String? = null
            var value: T? = null
            try {
                val finished = withTimeoutOrNull(CALL_TIMEOUT_MS) { runCatching { job.await() } }
                if (finished == null) {
                    job.cancel()
                    error = "timeout after ${CALL_TIMEOUT_MS / 1000}s"
                } else {
                    finished.onSuccess { value = it }.onFailure { error = describe(it) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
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

    private fun describe(e: Throwable): String {
        val root = generateSequence(e) { it.cause }.last()
        val head = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        return (if (root !== e) "$head <- ${root.javaClass.simpleName}: ${root.message.orEmpty()}" else head).take(400)
    }

    private suspend fun refreshManga() {
        runCatching { graph.mangaExtensionManager.findAvailableExtensions() }
        runCatching { graph.mangaExtensionManager.checkForUpdates() }
        // The listing is a lazily shared flow: reading .value without a collector never fills it
        withTimeoutOrNull(60_000L) { graph.mangaExtensionManager.availableExtensionsFlow.first { it.isNotEmpty() } }
        log("manga listing: ${graph.mangaExtensionManager.availableExtensionsFlow.value.size}")
    }

    private suspend fun refreshAnime() {
        runCatching { graph.animeExtensionManager.findAvailableExtensions() }
        runCatching { graph.animeExtensionManager.checkForUpdates() }
        // The listing is a lazily shared flow: reading .value without a collector never fills it
        withTimeoutOrNull(60_000L) { graph.animeExtensionManager.availableExtensionsFlow.first { it.isNotEmpty() } }
        log("anime listing: ${graph.animeExtensionManager.availableExtensionsFlow.value.size}")
    }

    private suspend fun refreshNovels(): List<LnReaderPluginIndexItem> {
        graph.lnReaderPluginStore.refreshCatalogs()
        val items = graph.lnReaderPluginStore.catalogsFlow.value.values
            .filterIsInstance<NovelStoreCatalog.Loaded>().flatMap { it.plugins }.distinctBy { it.id }
        log("novel listing: ${items.size}")
        return items
    }

    private fun saveInstalls() {
        val tmp = File(dir, "installs.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(InstallRecord.serializer()), installs))
        tmp.renameTo(installsFile)
        writeStatus("running", null)
    }

    private fun saveResults() {
        val tmp = File(dir, "results.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(ExtensionResult.serializer()), results))
        tmp.renameTo(resultsFile)
        writeStatus("running", null)
    }

    private fun writeStatus(state: String, current: String?) {
        statusFile.writeText(
            """{"state":"$state","phase":"$phase","finished":$finished,"total":$total,"current":${current?.let { "\"$it\"" } ?: "null"},"updated":"${Instant.now()}"}""",
        )
    }

    private fun log(msg: String) = logcat(LogPriority.INFO) { "ExtHealth: $msg" }

    private companion object {
        const val CALL_TIMEOUT_MS = 60_000L
        const val INSTALL_TIMEOUT_MS = 180_000L
        const val LOAD_TIMEOUT_MS = 30_000L
        const val MAX_SOURCES = 2
    }
}
