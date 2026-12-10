package eu.kanade.tachiyomi.ui.simple.neko

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.ui.simple.DefaultSourcesManager
import eu.kanade.tachiyomi.ui.simple.neko.dex.DexRow
import eu.kanade.tachiyomi.ui.simple.neko.dex.DexTitle
import eu.kanade.tachiyomi.ui.simple.neko.dex.MangaDexApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.source.manga.service.MangaSourceManager

enum class NekoBrowsePage { HOME, SEARCH }

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NekoBrowseViewModel(
    network: NetworkHelper,
    json: Json,
    private val sources: MangaSourceManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val defaultSources: DefaultSourcesManager,
) : ViewModel() {

    val sourcesStatus: StateFlow<DefaultSourcesManager.Status> = defaultSources.status

    fun retrySources() {
        defaultSources.retry()
        loadHome()
    }

    data class State(
        val page: NekoBrowsePage = NekoBrowsePage.HOME,
        val loading: Boolean = true,
        val error: Boolean = false,
        val rows: List<DexRow> = emptyList(),
        val query: String = "",
        val results: List<DexTitle> = emptyList(),
        val resultsLoading: Boolean = false,
        val hasNext: Boolean = false,
        val searchPage: Int = 1,
        val searchError: Boolean = false,
        /** True while a tapped title waits for the MangaDex source to finish installing. */
        val waitingForSource: Boolean = false,
    )

    private val api = MangaDexApi(network, json)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    init {
        loadHome()
        // Make sure the default sources are on their way (cheap when they are already installed)
        defaultSources.ensureAsync()
    }

    fun loadHome() {
        _state.update { it.copy(loading = true, error = false) }
        viewModelScope.launch {
            val rows = runCatching { api.home() }.getOrElse {
                if (it is CancellationException) throw it
                emptyList()
            }
            _state.update { it.copy(loading = false, rows = rows, error = rows.isEmpty()) }
        }
    }

    fun setPage(page: NekoBrowsePage) {
        _state.update { it.copy(page = page) }
        if (page == NekoBrowsePage.SEARCH && _state.value.results.isEmpty() && !_state.value.resultsLoading) {
            search(_state.value.query)
        }
    }

    private var searchJob: Job? = null

    fun search(query: String) {
        _state.update { it.copy(query = query, results = emptyList(), searchPage = 1, hasNext = false) }
        runSearch(1)
    }

    fun loadMore() {
        val s = _state.value
        if (!s.hasNext || s.resultsLoading) return
        runSearch(s.searchPage + 1)
    }

    private fun runSearch(page: Int) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(resultsLoading = true) }
            _state.update { it.copy(searchError = false) }
            val result = runCatching { api.search(_state.value.query, page) }
            result.onSuccess { r ->
                _state.update {
                    it.copy(
                        results = if (page == 1) r.titles else it.results + r.titles,
                        hasNext = r.hasNext,
                        searchPage = page,
                        resultsLoading = false,
                    )
                }
            }.onFailure {
                if (it is CancellationException) throw it
                _state.update { s -> s.copy(resultsLoading = false, searchError = true) }
            }
        }
    }

    suspend fun random(): DexTitle? = api.random()

    /**
     * Finds or creates this app's own entry for a MangaDex title, through the installed MangaDex source,
     * so reading and downloading use the normal pipeline. Null when no MangaDex source is installed.
     */
    suspend fun localMangaId(title: DexTitle): Long? {
        var source = findSource()
        if (source == null) {
            // The default install may still be running: wait for it instead of failing
            _state.update { it.copy(waitingForSource = true) }
            defaultSources.awaitInstalled(MANGADEX_PKG)
            _state.update { it.copy(waitingForSource = false) }
            source = findSource() ?: return null
        }
        val sManga = SManga.create().apply {
            url = "/manga/${title.uuid}"
            this.title = title.title
            thumbnail_url = title.coverUrl.ifBlank { null }
        }
        return networkToLocalManga.await(sManga.toDomainManga(source.id)).id
    }

    private suspend fun findSource() = sources.getCatalogueSources()
        .filter { it.name.equals("MangaDex", ignoreCase = true) }
        .let { found -> found.firstOrNull { it.lang == "en" } ?: found.firstOrNull() }

    private companion object {
        const val MANGADEX_PKG = "eu.kanade.tachiyomi.extension.all.mangadex"
    }
}
