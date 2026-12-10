package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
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

sealed interface NovelStoreDialog {
    data class Create(val processing: Boolean = false, val errorMessage: String? = null) : NovelStoreDialog
    data class Delete(val store: NovelPluginStore) : NovelStoreDialog
}

@Immutable
data class NovelStoresState(
    val stores: List<NovelPluginStore> = emptyList(),
    val catalogs: Map<String, NovelStoreCatalog> = emptyMap(),
    val dialog: NovelStoreDialog? = null,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NovelStoresViewModel(
    private val pluginStore: LnReaderPluginStore,
) : ViewModel() {

    private val dialog = MutableStateFlow<NovelStoreDialog?>(null)

    val state: StateFlow<NovelStoresState> = combine(
        pluginStore.storesFlow,
        pluginStore.catalogsFlow,
        dialog,
    ) { stores, catalogs, dialog -> NovelStoresState(stores, catalogs, dialog) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), NovelStoresState())

    init {
        viewModelScope.launch { pluginStore.refreshCatalogs(onlyMissing = true) }
    }

    fun createStore(url: String) {
        viewModelScope.launch {
            dialog.update { (it as? NovelStoreDialog.Create)?.copy(processing = true, errorMessage = null) ?: it }
            pluginStore.addStore(url)
                .onSuccess { dismissDialog() }
                .onFailure { error ->
                    dialog.update {
                        (it as? NovelStoreDialog.Create)?.copy(
                            processing = false,
                            errorMessage = error.message ?: error.javaClass.simpleName,
                        ) ?: it
                    }
                }
        }
    }

    fun deleteStore(url: String) = pluginStore.removeStore(url)

    fun setEnabled(url: String, enabled: Boolean) {
        pluginStore.setStoreEnabled(url, enabled)
        if (enabled) viewModelScope.launch { pluginStore.refreshCatalog(url) }
    }

    fun refresh() {
        viewModelScope.launch { pluginStore.refreshCatalogs() }
    }

    fun showDialog(dialog: NovelStoreDialog) = this.dialog.update { dialog }

    fun dismissDialog() = dialog.update { null }
}
