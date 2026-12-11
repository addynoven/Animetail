package eu.kanade.tachiyomi.ui.simple

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.ui.ModePreferences
import eu.kanade.domain.ui.defaults.DefaultSourcesConfig
import eu.kanade.domain.ui.defaults.DefaultSourcesPlanner
import eu.kanade.domain.ui.defaults.ManagedEntry
import eu.kanade.domain.ui.defaults.SourceHealth
import eu.kanade.domain.ui.model.AppMode
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.novel.LnReaderPluginStore
import eu.kanade.tachiyomi.source.novel.NovelStoreCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.system.logcat

/**
 * Installs and maintains the default sources Simple mode searches, from [DefaultSourcesConfig].
 *
 * Extensions go through the private installer (no system prompt). Novel plugins go through the in-process
 * [LnReaderPluginStore]. Hand-installed sources are never touched: anything already installed counts as present.
 */
@Inject
@SingleIn(AppScope::class)
class DefaultSourcesManager(
    private val context: Context,
    preferenceStore: PreferenceStore,
    private val network: eu.kanade.tachiyomi.network.NetworkHelper,
    private val mangaExtensions: MangaExtensionManager,
    private val animeExtensions: AnimeExtensionManager,
    private val novels: LnReaderPluginStore,
    private val modePreferences: ModePreferences,
) {
    data class Status(
        val working: Boolean = false,
        /** Content keys where every source is dead or could not be installed. */
        val exhausted: Set<String> = emptySet(),
        /** Names being installed right now. */
        val installing: List<String> = emptyList(),
        /** A plain sentence when the last attempt could not finish (stores unreachable, install failed). */
        val error: String? = null,
        /** Counts sources marked dead, so a screen showing the active source picks the next one. */
        val deadCount: Int = 0,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val cachedConfig = preferenceStore.getString(Preference_CONFIG, "")
    private val lastFetch = preferenceStore.getLong(Preference_FETCHED, 0L)
    private val healthPref = preferenceStore.getString(Preference_HEALTH, "{}")
    private val managedPref = preferenceStore.getString(Preference_MANAGED, "")

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val justInstalled = mutableSetOf<String>()

    private val health = SourceHealth(
        initial = runCatching { json.decodeFromString<Map<String, Int>>(healthPref.get()) }.getOrDefault(emptyMap()),
    )

    fun builtIn(): DefaultSourcesConfig = runCatching {
        val text = context.assets.open(ASSET).bufferedReader().use { it.readText() }
        DefaultSourcesConfig.parse(text, BuildConfig.VERSION_CODE.toLong())
    }.getOrNull() ?: DefaultSourcesConfig()

    fun config(): DefaultSourcesConfig {
        val cached = cachedConfig.get().takeIf { it.isNotBlank() }
            ?.let { DefaultSourcesConfig.parse(it, BuildConfig.VERSION_CODE.toLong()) }
        return DefaultSourcesConfig.choose(builtIn(), cached, null)
    }

    /** Downloads the remote config when the cached one is older than its ttl. A bad download keeps the old copy. */
    suspend fun refreshConfig(force: Boolean = false) {
        val ttlMs = config().ttlHours * 3_600_000L
        if (!force && System.currentTimeMillis() - lastFetch.get() < ttlMs) return
        runCatching {
            val text = network.client.newCall(GET(REMOTE_URL)).awaitSuccess().body.string()
            val parsed = DefaultSourcesConfig.parse(text, BuildConfig.VERSION_CODE.toLong())
            if (parsed != null) {
                cachedConfig.set(text)
                lastFetch.set(System.currentTimeMillis())
            }
        }.onFailure { logcat(LogPriority.WARN, it) { "default sources config fetch failed" } }
    }

    /** The configured entries of a content key, in order, without the ones marked dead. */
    fun liveEntries(key: String): List<ManagedEntry> =
        config().entries(key).filterNot { it.id in health.dead() }

    /** The managed entry an installed extension package belongs to, if any. */
    fun entryForPackage(pkg: String): ManagedEntry? =
        ALL_KEYS.flatMap { config().entries(it) }.firstOrNull { it.pkg == pkg }

    /** Reports how a catalogue source answered, when it belongs to a managed entry. Other sources are ignored. */
    suspend fun reportSource(sourceId: Long, anime: Boolean, ok: Boolean) {
        val pkg = (if (anime) animeExtensions.getExtensionPackage(sourceId) else mangaExtensions.getExtensionPackage(sourceId))
            ?: return
        val entry = entryForPackage(pkg) ?: return
        report(entry.id, ok)
    }

    /** Reports whether a managed source answered. Enough failures in a row switch to the next fallback. */
    fun report(entryId: String, ok: Boolean) {
        val wasDead = health.isDead(entryId)
        if (ok) health.success(entryId) else health.failure(entryId)
        saveHealth()
        if (!wasDead && health.isDead(entryId)) {
            _status.update { it.copy(deadCount = it.deadCount + 1) }
            ensureAsync()
        }
    }

    /** Forget the dead marks and check everything again. Behind the Retry button. */
    fun retry() {
        health.reset()
        saveHealth()
        ensureAsync(forceRefresh = true)
    }

    fun ensureAsync(forceRefresh: Boolean = false) {
        scope.launch { ensure(forceRefresh) }
    }

    /**
     * Brings the installed set in line with the config for the ticked content types. Only does work in Simple mode.
     * Cheap when everything is already there: nothing is downloaded unless something is missing.
     */
    suspend fun ensure(forceRefresh: Boolean = false): Unit = mutex.withLock {
        if (modePreferences.appMode.get() != AppMode.SIMPLE) return@withLock
        val visibility = modePreferences.visibility()
        val keys = buildList {
            if (visibility.manga) add(DefaultSourcesConfig.KEY_MANGA)
            if (visibility.novels) add(DefaultSourcesConfig.KEY_NOVELS)
            if (visibility.anime) {
                add(DefaultSourcesConfig.KEY_ANIME)
                add(DefaultSourcesConfig.KEY_MOVIES)
            }
        }
        if (forceRefresh) refreshConfig(force = true) else refreshConfig()

        var refreshedStores = false
        repeat(MAX_ROUNDS) {
            val config = config()
            val installedExt = installedPackages()
            val installedNovels = novels.pluginsFlow.value.map { it.id }.toSet()
            val plans = keys.associateWith { key ->
                DefaultSourcesPlanner.plan(
                    entries = config.entries(key),
                    activeCount = config.activeCount(key),
                    dead = health.dead(),
                    isInstalled = { isInstalled(it, installedExt, installedNovels) },
                )
            }
            _status.update { it.copy(exhausted = plans.filterValues { p -> p.exhausted }.keys) }
            val missing = plans.values.flatMap { it.toInstall }.distinctBy { it.id }
            if (missing.isEmpty()) {
                _status.update { it.copy(working = false) }
                return@withLock
            }
            _status.update { it.copy(working = true, installing = missing.map { m -> m.name }, error = null) }
            logcat(LogPriority.INFO) { "default sources: installing ${missing.map { it.id }}" }
            if (!refreshedStores) {
                refreshedStores = true
                refreshStores(missing)
            }
            var unreachable = false
            missing.forEach { entry ->
                if (entry.kind != ManagedEntry.KIND_NOVEL && !isListed(entry)) {
                    // The stores did not list it (offline or not loaded yet): not the source's fault, so it is not
                    // marked dead; try again shortly
                    unreachable = true
                    logcat(LogPriority.WARN) { "default source ${entry.id} is not in any store listing" }
                } else if (installEntry(entry)) {
                    health.success(entry.id)
                } else {
                    health.failure(entry.id)
                }
            }
            saveHealth()
            if (unreachable) {
                _status.update {
                    it.copy(working = false, installing = emptyList(), error = "Couldn't reach the extension stores. Check your connection and retry.")
                }
                if (retries++ < MAX_STORE_RETRIES) {
                    scope.launch {
                        kotlinx.coroutines.delay(20_000L * retries)
                        ensure()
                    }
                }
                return@withLock
            }
        }
        retries = 0
        _status.update { it.copy(working = false, installing = emptyList()) }
    }

    private var retries = 0

    private fun isListed(entry: ManagedEntry): Boolean = when (entry.kind) {
        ManagedEntry.KIND_MANGA -> mangaExtensions.availableExtensionsFlow.value.any { it.pkgName == entry.pkg }
        ManagedEntry.KIND_ANIME -> animeExtensions.availableExtensionsFlow.value.any { it.pkgName == entry.pkg }
        else -> true
    }

    /**
     * Triggers the default install and waits until [pkg] is installed (or [timeoutMs] passes). Used when the user
     * taps something that needs a source that is still being set up.
     */
    suspend fun awaitInstalled(pkg: String, timeoutMs: Long = 180_000L): Boolean {
        ensureAsync()
        return withTimeoutOrNull(timeoutMs) {
            while (pkg !in installedPackages()) kotlinx.coroutines.delay(1_000L)
            true
        } == true
    }

    /** Background job: refresh config and stores, update managed extensions and plugins, then top up. */
    suspend fun updateManaged() {
        refreshConfig()
        val managed = managedPref.get().split(',').filter { it.isNotBlank() }.toSet()
        if (managed.isEmpty()) {
            ensure()
            return
        }
        runCatching { mangaExtensions.checkForUpdates() }
        runCatching { animeExtensions.checkForUpdates() }
        mangaExtensions.getLoadedExtensions()
            .filter { it.pkgName in managed }
            .forEach { ext -> runCatching { awaitInstall(mangaExtensions.updateExtension(ext)) } }
        animeExtensions.getLoadedExtensions()
            .filter { it.pkgName in managed }
            .forEach { ext -> runCatching { awaitInstall(animeExtensions.updateExtension(ext)) } }
        val url = LnReaderPluginStore.DEFAULT_REPO_URL
        novels.refreshCatalog(url)
        (novels.catalogsFlow.value[url] as? NovelStoreCatalog.Loaded)?.plugins?.forEach { item ->
            val have = novels.pluginsFlow.value.firstOrNull { it.id == item.id && it.id in managed }
            if (have != null && LnReaderPluginStore.isNewerVersion(item.version, have.version)) {
                novels.installPlugin(item, url)
            }
        }
        ensure()
    }

    private suspend fun installedPackages(): Set<String> =
        (mangaExtensions.getLoadedExtensions().map { it.pkgName } +
            animeExtensions.getLoadedExtensions().map { it.pkgName }).toSet() + justInstalled

    private fun isInstalled(entry: ManagedEntry, ext: Set<String>, novelIds: Set<String>): Boolean =
        if (entry.kind == ManagedEntry.KIND_NOVEL) entry.pkg in novelIds else entry.pkg in ext

    private suspend fun refreshStores(missing: List<ManagedEntry>) {
        // findAvailableExtensions() is the call the Extensions screen makes (the one that is known to list everything);
        // checkForUpdates() runs after it as a second try. Then wait a little for the listing to contain what we need.
        if (missing.any { it.kind == ManagedEntry.KIND_MANGA }) {
            runCatching { mangaExtensions.findAvailableExtensions() }
            runCatching { mangaExtensions.checkForUpdates() }
            val wanted = missing.filter { it.kind == ManagedEntry.KIND_MANGA }.map { it.pkg }
            withTimeoutOrNull(8_000L) {
                while (!wanted.all { w -> mangaExtensions.availableExtensionsFlow.value.any { it.pkgName == w } }) {
                    kotlinx.coroutines.delay(500L)
                }
            }
            logcat(LogPriority.INFO) {
                val all = mangaExtensions.availableExtensionsFlow.value
                "store listing: ${all.size} manga extensions, wanted ${wanted.map { w -> w to all.any { it.pkgName == w } }}"
            }
        }
        if (missing.any { it.kind == ManagedEntry.KIND_ANIME }) {
            runCatching { animeExtensions.findAvailableExtensions() }
            runCatching { animeExtensions.checkForUpdates() }
        }
        if (missing.any { it.kind == ManagedEntry.KIND_NOVEL }) {
            runCatching { novels.refreshCatalog(LnReaderPluginStore.DEFAULT_REPO_URL) }
        }
    }

    private suspend fun installEntry(entry: ManagedEntry): Boolean {
        val ok = runCatching {
            when (entry.kind) {
                ManagedEntry.KIND_MANGA -> {
                    val ext = mangaExtensions.availableExtensionsFlow.value.firstOrNull { it.pkgName == entry.pkg }
                    ext != null && awaitInstall(mangaExtensions.installPrivately(ext))
                }
                ManagedEntry.KIND_ANIME -> {
                    val ext = animeExtensions.availableExtensionsFlow.value.firstOrNull { it.pkgName == entry.pkg }
                    ext != null && awaitInstall(animeExtensions.installPrivately(ext))
                }
                else -> {
                    val url = LnReaderPluginStore.DEFAULT_REPO_URL
                    val item = (novels.catalogsFlow.value[url] as? NovelStoreCatalog.Loaded)?.plugins
                        ?.firstOrNull { it.id == entry.pkg }
                    item != null && novels.installPlugin(item, url).isSuccess
                }
            }
        }.onFailure {
            logcat(LogPriority.WARN, it) { "default source ${entry.id} failed to install" }
            _status.update { st -> st.copy(error = "Couldn't install ${entry.name.ifBlank { entry.id }}. Retry in a moment.") }
        }.getOrDefault(false)
        if (ok) {
            justInstalled += entry.pkg
            managedPref.set((managedPref.get().split(',').filter { it.isNotBlank() } + entry.pkg).distinct().joinToString(","))
        }
        return ok
    }

    private suspend fun awaitInstall(steps: kotlinx.coroutines.flow.Flow<InstallStep>): Boolean =
        withTimeoutOrNull(INSTALL_TIMEOUT_MS) { steps.first { it.isCompleted() } } == InstallStep.Installed

    private fun saveHealth() {
        healthPref.set(json.encodeToString(health.snapshot()))
    }

    companion object {
        const val ASSET = "default-sources.json"
        const val REMOTE_URL =
            "https://raw.githubusercontent.com/addynoven/NeonManga/custom/config/default-sources.json"
        private const val MAX_ROUNDS = 6
        private const val MAX_STORE_RETRIES = 3
        private const val INSTALL_TIMEOUT_MS = 180_000L
        private val ALL_KEYS = listOf(
            DefaultSourcesConfig.KEY_MANGA,
            DefaultSourcesConfig.KEY_ANIME,
            DefaultSourcesConfig.KEY_MOVIES,
            DefaultSourcesConfig.KEY_NOVELS,
        )
        // Machine state, kept out of backups
        private val Preference_CONFIG = tachiyomi.core.common.preference.Preference.appStateKey("default_sources_config")
        private val Preference_FETCHED = tachiyomi.core.common.preference.Preference.appStateKey("default_sources_fetched")
        private val Preference_HEALTH = tachiyomi.core.common.preference.Preference.appStateKey("default_sources_health")
        private val Preference_MANAGED = tachiyomi.core.common.preference.Preference.appStateKey("default_sources_managed")
    }
}
