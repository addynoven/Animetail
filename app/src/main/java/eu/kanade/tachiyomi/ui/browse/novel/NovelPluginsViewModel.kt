package eu.kanade.tachiyomi.ui.browse.novel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.source.novel.InstalledLnReaderPlugin
import eu.kanade.tachiyomi.source.novel.LnReaderPluginIndexItem
import eu.kanade.tachiyomi.source.novel.LnReaderPluginStore
import eu.kanade.tachiyomi.source.novel.NovelPluginStore
import eu.kanade.tachiyomi.source.novel.NovelStoreCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/** A plugin offered by one store. The same plugin id may be offered by several stores. */
@Immutable
data class NovelPluginEntry(
    val store: NovelPluginStore,
    val item: LnReaderPluginIndexItem,
    val installed: InstalledLnReaderPlugin?,
) {
    val hasUpdate: Boolean
        get() = installed != null && LnReaderPluginStore.isNewerVersion(item.version, installed.version)
}

@Immutable
data class NovelPluginsState(
    val stores: List<NovelPluginStore> = emptyList(),
    val catalogs: Map<String, NovelStoreCatalog> = emptyMap(),
    val installed: List<InstalledLnReaderPlugin> = emptyList(),
    val installing: Set<String> = emptySet(),
) {
    private val installedById = installed.associateBy { it.id }

    /** Plugins of the enabled stores, or of the single store [storeUrl] (enabled or not). */
    fun entries(storeUrl: String? = null): List<NovelPluginEntry> {
        return stores
            .filter { if (storeUrl != null) it.url == storeUrl else it.enabled }
            .flatMap { store ->
                (catalogs[store.url] as? NovelStoreCatalog.Loaded)?.plugins.orEmpty()
                    .map { NovelPluginEntry(store, it, installedById[it.id]) }
            }
    }

    fun catalog(storeUrl: String): NovelStoreCatalog? = catalogs[storeUrl]

    val isLoading: Boolean
        get() = stores.any { it.enabled && catalogs[it.url].let { c -> c == null || c is NovelStoreCatalog.Loading } }

    val failures: List<Pair<NovelPluginStore, String>>
        get() = stores.filter { it.enabled }.mapNotNull { store ->
            (catalogs[store.url] as? NovelStoreCatalog.Failed)?.let { store to it.message }
        }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NovelPluginsViewModel(
    private val pluginStore: LnReaderPluginStore,
) : ViewModel() {

    private val installing = MutableStateFlow<Set<String>>(emptySet())

    val state: StateFlow<NovelPluginsState> = combine(
        pluginStore.storesFlow,
        pluginStore.catalogsFlow,
        pluginStore.pluginsFlow,
        installing,
    ) { stores, catalogs, installed, installing ->
        NovelPluginsState(stores, catalogs, installed, installing)
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), NovelPluginsState())

    init {
        refresh(onlyMissing = true)
    }

    fun refresh(onlyMissing: Boolean = false) {
        viewModelScope.launch { pluginStore.refreshCatalogs(onlyMissing) }
    }

    fun refreshStore(storeUrl: String) {
        viewModelScope.launch { pluginStore.refreshCatalog(storeUrl) }
    }

    /** Installs or updates one plugin. [onResult] receives the outcome once it has finished. */
    fun install(entry: NovelPluginEntry, onResult: (Result<InstalledLnReaderPlugin>) -> Unit = {}) {
        val id = entry.item.id
        if (id in installing.value) return
        viewModelScope.launch {
            installing.update { it + id }
            val result = pluginStore.installPlugin(entry.item, entry.store.url)
            installing.update { it - id }
            onResult(result)
        }
    }

    fun updateAll(entries: List<NovelPluginEntry>, onDone: (updated: Int) -> Unit = {}) {
        viewModelScope.launch {
            var updated = 0
            entries.filter { it.hasUpdate }.distinctBy { it.item.id }.forEach { entry ->
                installing.update { it + entry.item.id }
                if (pluginStore.installPlugin(entry.item, entry.store.url).isSuccess) updated++
                installing.update { it - entry.item.id }
            }
            onDone(updated)
        }
    }

    fun uninstall(pluginId: String) = pluginStore.removePlugin(pluginId)

    fun setPluginEnabled(pluginId: String, enabled: Boolean) = pluginStore.setEnabled(pluginId, enabled)
}
