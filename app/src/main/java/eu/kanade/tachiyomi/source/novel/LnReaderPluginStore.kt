package eu.kanade.tachiyomi.source.novel

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.withIOContext

@Inject
@SingleIn(AppScope::class)
class LnReaderPluginStore(
    private val preferenceStore: PreferenceStore,
    private val network: NetworkHelper,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val installedPref = preferenceStore.getString("lnreader_plugins_v1", "[]")
    private val storesPref = preferenceStore.getString("lnreader_stores_v1", "")

    // Single repo URL used before multiple stores existed; only read to migrate it.
    private val legacyRepoUrlPref = preferenceStore.getString("lnreader_repo_url_v1", DEFAULT_REPO_URL)

    private val _pluginsFlow = MutableStateFlow(loadPlugins())
    val pluginsFlow: StateFlow<List<InstalledLnReaderPlugin>> = _pluginsFlow.asStateFlow()

    private val _storesFlow = MutableStateFlow(loadStores())
    val storesFlow: StateFlow<List<NovelPluginStore>> = _storesFlow.asStateFlow()

    private val _catalogsFlow = MutableStateFlow<Map<String, NovelStoreCatalog>>(emptyMap())

    /** Last fetched index of every store, keyed by store URL. Missing means not fetched yet. */
    val catalogsFlow: StateFlow<Map<String, NovelStoreCatalog>> = _catalogsFlow.asStateFlow()

    private fun loadPlugins(): List<InstalledLnReaderPlugin> {
        return runCatching {
            json.decodeFromString<List<InstalledLnReaderPlugin>>(installedPref.get())
        }.getOrDefault(emptyList())
    }

    /** Stores are seeded with the default LNReader repo, plus the old single custom URL if one was set. */
    private fun loadStores(): List<NovelPluginStore> {
        val saved = storesPref.get()
        if (saved.isNotBlank()) {
            runCatching { json.decodeFromString<List<NovelPluginStore>>(saved) }
                .getOrNull()
                ?.let { return it }
        }
        val seeded = buildList {
            add(NovelPluginStore(DEFAULT_REPO_URL, DEFAULT_STORE_NAME))
            val legacy = legacyRepoUrlPref.get().trim()
            if (legacy.isNotEmpty() && legacy != DEFAULT_REPO_URL) {
                add(NovelPluginStore(legacy, storeNameFor(legacy)))
            }
        }
        storesPref.set(json.encodeToString(seeded))
        return seeded
    }

    private fun save(plugins: List<InstalledLnReaderPlugin>) {
        installedPref.set(json.encodeToString(plugins))
        _pluginsFlow.value = plugins
    }

    private fun saveStores(stores: List<NovelPluginStore>) {
        storesPref.set(json.encodeToString(stores))
        _storesFlow.value = stores
    }

    suspend fun fetchCatalog(repoUrl: String): Result<List<LnReaderPluginIndexItem>> = withIOContext {
        runCatching {
            val body = network.client.newCall(GET(repoUrl)).awaitSuccess().body.string()
            json.decodeFromString<List<LnReaderPluginIndexItem>>(body)
        }
    }

    /** Fetches one store's index and publishes the result to [catalogsFlow]. */
    suspend fun refreshCatalog(storeUrl: String) {
        _catalogsFlow.update { it + (storeUrl to NovelStoreCatalog.Loading) }
        val result = fetchCatalog(storeUrl)
            .fold(
                onSuccess = { NovelStoreCatalog.Loaded(it) },
                onFailure = { NovelStoreCatalog.Failed(it.message ?: it.javaClass.simpleName) },
            )
        _catalogsFlow.update { it + (storeUrl to result) }
    }

    /** Refreshes every enabled store, or only the ones not fetched yet. */
    suspend fun refreshCatalogs(onlyMissing: Boolean = false) {
        val urls = _storesFlow.value.filter { it.enabled }.map { it.url }
        coroutineScope {
            urls
                .filter { !onlyMissing || _catalogsFlow.value[it] == null }
                .map { async { refreshCatalog(it) } }
                .awaitAll()
        }
    }

    /**
     * Adds a store after checking that its index can be fetched and is not empty.
     * Fails when the URL is invalid or the store is already known.
     */
    suspend fun addStore(rawUrl: String): Result<NovelPluginStore> {
        val url = rawUrl.trim()
        if (url.toHttpUrlOrNull() == null) {
            return Result.failure(IllegalArgumentException(INVALID_URL))
        }
        if (_storesFlow.value.any { it.url == url }) {
            return Result.failure(IllegalArgumentException(ALREADY_EXISTS))
        }
        return fetchCatalog(url).mapCatching { plugins ->
            if (plugins.isEmpty()) throw IllegalArgumentException(NO_PLUGINS)
            val store = NovelPluginStore(url, storeNameFor(url))
            saveStores(_storesFlow.value + store)
            _catalogsFlow.update { it + (url to NovelStoreCatalog.Loaded(plugins)) }
            store
        }
    }

    fun removeStore(url: String) {
        saveStores(_storesFlow.value.filterNot { it.url == url })
        _catalogsFlow.update { it - url }
    }

    fun setStoreEnabled(url: String, enabled: Boolean) {
        saveStores(_storesFlow.value.map { if (it.url == url) it.copy(enabled = enabled) else it })
    }

    suspend fun installPlugin(item: LnReaderPluginIndexItem, storeUrl: String = ""): Result<InstalledLnReaderPlugin> =
        withIOContext {
            runCatching {
                val script = network.client.newCall(GET(item.url)).awaitSuccess().body.string()
                val installed = InstalledLnReaderPlugin(
                    id = item.id,
                    name = item.name,
                    site = item.site,
                    lang = item.lang,
                    version = item.version,
                    url = item.url,
                    iconUrl = item.iconUrl,
                    script = script,
                    enabled = _pluginsFlow.value.firstOrNull { it.id == item.id }?.enabled ?: true,
                    storeUrl = storeUrl,
                )
                val updated = _pluginsFlow.value.filterNot { it.id == item.id } + installed
                save(updated)
                installed
            }
        }

    fun setEnabled(pluginId: String, enabled: Boolean) {
        save(_pluginsFlow.value.map { if (it.id == pluginId) it.copy(enabled = enabled) else it })
    }

    fun removePlugin(pluginId: String) {
        save(_pluginsFlow.value.filterNot { it.id == pluginId })
    }

    companion object {
        const val DEFAULT_REPO_URL =
            "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json"
        const val DEFAULT_STORE_NAME = "LNReader"

        const val INVALID_URL = "invalid_url"
        const val ALREADY_EXISTS = "already_exists"
        const val NO_PLUGINS = "no_plugins"

        /** `owner/repo` for GitHub raw URLs, the host name for anything else. */
        fun storeNameFor(url: String): String {
            val parsed = url.toHttpUrlOrNull() ?: return url
            if (parsed.host == "raw.githubusercontent.com" && parsed.pathSegments.size >= 2) {
                return parsed.pathSegments.take(2).joinToString("/")
            }
            return parsed.host
        }

        /** True when [candidate] is a newer dotted version than [installed]; unequal unparsable versions count as newer. */
        fun isNewerVersion(candidate: String, installed: String): Boolean {
            if (candidate == installed) return false
            val a = candidate.removePrefix("v").split('.')
            val b = installed.removePrefix("v").split('.')
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrNull(i)?.toIntOrNull()
                val y = b.getOrNull(i)?.toIntOrNull()
                if (x == null || y == null) return true
                if (x != y) return x > y
            }
            return false
        }
    }
}
