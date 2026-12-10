package eu.kanade.tachiyomi.ui.simple.neko

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.ui.defaults.DefaultSourcesConfig
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.simple.DefaultSourcesManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.browse.BrowseRow
import tachiyomi.domain.browse.BrowseTitle
import tachiyomi.domain.browse.SourceBrowse
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga

enum class NekoBrowsePage { HOME, SEARCH }

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NekoBrowseViewModel(
    context: Context,
    private val mangaExtensions: MangaExtensionManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val defaultSources: DefaultSourcesManager,
) : ViewModel() {

    val sourcesStatus: StateFlow<DefaultSourcesManager.Status> = defaultSources.status

    fun retrySources() {
        defaultSources.retry()
        browse.retry()
        loadHome()
    }

    data class State(
        val page: NekoBrowsePage = NekoBrowsePage.HOME,
        val loading: Boolean = true,
        val error: Boolean = false,
        val rows: List<BrowseRow> = emptyList(),
        /** Entry id of the source Browse is showing right now (MangaFire, Mangakakalot or MangaDex). */
        val sourceId: String? = null,
        val query: String = "",
        val results: List<BrowseTitle> = emptyList(),
        val resultsLoading: Boolean = false,
        val hasNext: Boolean = false,
        val searchPage: Int = 1,
        val searchError: Boolean = false,
        /** The source of the first page of the current search; the next pages stay in it. */
        val searchSource: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val browse = SourceBrowse(
        sources = ::installed,
        cache = FileBrowseCache(context),
    )

    init {
        loadHome()
        // Make sure the default sources are on their way (cheap when they are already installed)
        defaultSources.ensureAsync()
        // The sources finish installing after the first load: load again when the first one shows up
        viewModelScope.launch {
            defaultSources.status.collect { status ->
                // Also when a source with a higher priority than the one on screen has just arrived (for example MangaFire
                // finishing its install after Browse first loaded from MangaDex)
                if (!status.working && !_state.value.loading &&
                    (_state.value.rows.isEmpty() || installed().firstOrNull()?.id != _state.value.sourceId)
                ) {
                    browse.retry()
                    loadHome()
                }
            }
        }
    }

    private var homeJob: Job? = null

    fun loadHome() {
        _state.update { it.copy(loading = it.rows.isEmpty(), error = false) }
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            try {
                val home = browse.home()
                _state.update { it.copy(loading = false, rows = home.rows, sourceId = home.sourceId, error = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = it.rows.isEmpty()) }
            }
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
        _state.update { it.copy(query = query, results = emptyList(), searchPage = 1, hasNext = false, searchSource = null) }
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
            _state.update { it.copy(resultsLoading = true, searchError = false) }
            try {
                val r = browse.search(_state.value.query, page, only = _state.value.searchSource)
                _state.update {
                    it.copy(
                        results = if (page == 1) r.page.titles else it.results + r.page.titles.filterNot { n -> it.results.any { o -> o.id == n.id } },
                        hasNext = r.page.hasNext,
                        searchPage = page,
                        searchSource = r.sourceId,
                        resultsLoading = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(resultsLoading = false, searchError = it.results.isEmpty()) }
            }
        }
    }

    /** Request headers of a source (user agent, referer) for its cover images. */
    fun coverHeaders(sourceKey: String): Map<String, String> =
        (known.firstOrNull { it.id == sourceKey }?.source as? HttpSource)?.headers?.toMultimap()
            ?.mapValues { it.value.first() }.orEmpty()

    /** The installed default manga extensions as Browse sources, in the configured order (MangaFire, Mangakakalot, MangaDex). */
    private suspend fun installed(): List<ExtensionBrowseSource> {
        val loaded = mangaExtensions.getLoadedExtensions()
        return defaultSources.liveEntries(DefaultSourcesConfig.KEY_MANGA).mapNotNull { entry ->
            val sources = loaded.firstOrNull { it.pkgName == entry.pkg }?.sources
                ?.filterIsInstance<CatalogueSource>().orEmpty()
            val source = sources.firstOrNull { it.lang == "en" } ?: sources.firstOrNull()
            source?.let { ExtensionBrowseSource(entry.id, it) }
        }.also { known = it }
    }

    @Volatile private var known: List<ExtensionBrowseSource> = emptyList()

    /**
     * This app's own entry for a tapped title, in the source it was listed by (no matching, no fallback to
     * another source). Null when the source failed; the caller shows a plain message and the user taps again.
     */
    suspend fun open(title: BrowseTitle): Long? = try {
        val source = (known.firstOrNull { it.id == title.sourceKey } ?: installed().firstOrNull { it.id == title.sourceKey })
            ?.source ?: return null
        withContext(Dispatchers.IO) {
            val sManga = SManga.create().apply {
                url = title.url
                this.title = title.title
                thumbnail_url = title.coverUrl.ifBlank { null }
            }
            networkToLocalManga.await(sManga.toDomainManga(source.id)).id
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
