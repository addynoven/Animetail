package eu.kanade.tachiyomi.source.novel

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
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
    private val repoUrlPref = preferenceStore.getString("lnreader_repo_url_v1", DEFAULT_REPO_URL)

    private val _pluginsFlow = MutableStateFlow(loadPlugins())
    val pluginsFlow: StateFlow<List<InstalledLnReaderPlugin>> = _pluginsFlow.asStateFlow()

    private fun loadPlugins(): List<InstalledLnReaderPlugin> {
        return runCatching {
            json.decodeFromString<List<InstalledLnReaderPlugin>>(installedPref.get())
        }.getOrDefault(emptyList())
    }

    private fun save(plugins: List<InstalledLnReaderPlugin>) {
        installedPref.set(json.encodeToString(plugins))
        _pluginsFlow.value = plugins
    }

    fun getRepoUrl(): String = repoUrlPref.get()

    fun setRepoUrl(url: String) {
        repoUrlPref.set(url.trim())
    }

    suspend fun fetchCatalog(repoUrl: String = getRepoUrl()): Result<List<LnReaderPluginIndexItem>> = withIOContext {
        runCatching {
            val body = network.client.newCall(GET(repoUrl)).awaitSuccess().body.string()
            json.decodeFromString<List<LnReaderPluginIndexItem>>(body)
        }
    }

    suspend fun installPlugin(item: LnReaderPluginIndexItem): Result<InstalledLnReaderPlugin> = withIOContext {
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
                enabled = true,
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
    }
}
