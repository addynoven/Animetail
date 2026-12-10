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
import eu.kanade.domain.related.RelatedProviderSetup
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.defaults.DefaultSourcesConfig
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.ui.simple.DefaultSourcesManager
import eu.kanade.tachiyomi.ui.simple.neko.dex.AnilistBrowseProvider
import eu.kanade.tachiyomi.ui.simple.neko.dex.FileBrowseCache
import eu.kanade.tachiyomi.ui.simple.neko.dex.MangaDexApi
import eu.kanade.tachiyomi.ui.simple.neko.dex.MangaDexBrowseProvider
import eu.kanade.tachiyomi.ui.simple.neko.dex.PrefResolveStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.browse.BrowseChain
import tachiyomi.domain.browse.BrowseRow
import tachiyomi.domain.browse.BrowseTitle
import tachiyomi.domain.browse.ResolveCandidate
import tachiyomi.domain.browse.ResolveHit
import tachiyomi.domain.browse.TitleResolver
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga

enum class NekoBrowsePage { HOME, SEARCH }

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NekoBrowseViewModel(
    context: Context,
    network: NetworkHelper,
    json: Json,
    preferenceStore: PreferenceStore,
    sourcePreferences: SourcePreferences,
    private val mangaExtensions: MangaExtensionManager,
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
        val rows: List<BrowseRow> = emptyList(),
        /** The rows are saved ones because no provider answered. */
        val offline: Boolean = false,
        val query: String = "",
        val results: List<BrowseTitle> = emptyList(),
        val resultsLoading: Boolean = false,
        val hasNext: Boolean = false,
        val searchPage: Int = 1,
        val searchError: Boolean = false,
        /** True while a tapped title waits for the sources to finish installing. */
        val waitingForSource: Boolean = false,
        /** Name of the source a title was opened from because MangaDex had no readable chapters. */
        val fallbackNotice: String? = null,
        /** Looking for another source because the first one had no chapters. */
        val searchingOtherSource: Boolean = false,
    )

    private val api = MangaDexApi(network, json)

    // MangaDex first, then AniList (when the related-titles switch for it is on). One breaker for the whole app.
    private val chain = BrowseChain(
        providers = buildList {
            add(MangaDexBrowseProvider(api))
            if (sourcePreferences.relatedUseAnilist.get()) add(AnilistBrowseProvider(network, json))
        },
        cache = FileBrowseCache(context),
        breaker = RelatedProviderSetup.breaker,
    )
    private val resolver = TitleResolver(
        store = PrefResolveStore(preferenceStore, json),
        report = { entryId, ok -> defaultSources.report(entryId, ok) },
        onSkipped = { _state.update { it.copy(searchingOtherSource = true) } },
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    init {
        loadHome()
        // Make sure the default sources are on their way (cheap when they are already installed)
        defaultSources.ensureAsync()
    }

    private var homeJob: Job? = null

    fun loadHome() {
        _state.update { it.copy(loading = it.rows.isEmpty(), error = false) }
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            chain.home()
                .catch { e ->
                    if (e is CancellationException) throw e
                    _state.update { it.copy(loading = false, error = it.rows.isEmpty()) }
                }
                .collect { r ->
                    _state.update { it.copy(loading = false, rows = r.value, offline = r.offline, error = false) }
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
            _state.update { it.copy(resultsLoading = true, searchError = false) }
            chain.search(_state.value.query, page)
                .catch { e ->
                    if (e is CancellationException) throw e
                    _state.update { it.copy(resultsLoading = false, searchError = it.results.isEmpty()) }
                }
                .collect { r ->
                    _state.update {
                        it.copy(
                            results = if (page == 1) r.value.titles else it.results.filterNot { old -> r.value.titles.any { n -> n.id == old.id } } + r.value.titles,
                            hasNext = r.value.hasNext,
                            searchPage = page,
                            resultsLoading = false,
                        )
                    }
                }
        }
    }

    suspend fun random(): BrowseTitle? = api.random()?.let {
        BrowseTitle("md:${it.uuid}", it.title, it.coverUrl, mangadexId = it.uuid, origin = "mangadex")
    }

    private class Installed(val entryId: String, val source: CatalogueSource)

    /** The installed default manga extensions, in the configured order, without dead ones. */
    private suspend fun installed(): List<Installed> {
        val loaded = mangaExtensions.getLoadedExtensions()
        return defaultSources.liveEntries(DefaultSourcesConfig.KEY_MANGA).mapNotNull { entry ->
            val sources = loaded.firstOrNull { it.pkgName == entry.pkg }?.sources
                ?.filterIsInstance<CatalogueSource>().orEmpty()
            val source = sources.firstOrNull { it.lang == "en" } ?: sources.firstOrNull()
            source?.let { Installed(entry.id, it) }
        }
    }

    /**
     * Finds or creates this app's own entry for a tapped title, through the default extensions: MangaDex by
     * exact id when the title came from MangaDex, otherwise by a strict title match in each extension in order
     * (the answer is remembered). Reading and downloading use the normal pipeline. Null only when every
     * extension failed or none is installed yet after waiting for the default install.
     */
    suspend fun localMangaId(title: BrowseTitle): Long? {
        var available = installed()
        if (available.isEmpty()) {
            // The default install may still be running: wait for it instead of failing
            _state.update { it.copy(waitingForSource = true) }
            defaultSources.awaitInstalled(MANGADEX_PKG)
            _state.update { it.copy(waitingForSource = false) }
            available = installed()
            if (available.isEmpty()) return null
        }

        val dex = available.firstOrNull { it.entryId == MANGADEX_ENTRY }
        val candidates = available.map { inst ->
            val exact = if (inst.entryId == MANGADEX_ENTRY && title.mangadexId != null) {
                ResolveHit(title.title, "/manga/${title.mangadexId}", title.coverUrl)
            } else {
                null
            }
            ResolveCandidate(
                id = inst.entryId,
                search = { q ->
                    inst.source.getSearchManga(1, q, FilterList()).mangas
                        .map { ResolveHit(it.title, it.url, it.thumbnail_url) }
                },
                hasChapters = { hit -> hasReadableChapters(inst.source, hit) },
                direct = exact,
            )
        }
        _state.update { it.copy(fallbackNotice = null) }
        _state.update { it.copy(searchingOtherSource = false) }
        val resolved = try {
            resolver.resolve(title.title, candidates)
        } finally {
            _state.update { it.copy(searchingOtherSource = false) }
        }
        if (resolved == null) {
            // A tap after this is an explicit retry: look at every source again
            resolver.forget(title.title)
            return null
        }
        val source = available.first { it.entryId == resolved.candidateId }.source
        if (dex != null && resolved.candidateId != MANGADEX_ENTRY && title.mangadexId != null) {
            val name = source.name
            _state.update { it.copy(fallbackNotice = name) }
        }
        return create(source, resolved.hit.url, resolved.hit.title, resolved.hit.thumbnailUrl ?: title.coverUrl)
    }

    /** At least one chapter that the app can read itself (chapters that only link to another website do not count). */
    private suspend fun hasReadableChapters(source: CatalogueSource, hit: ResolveHit): Boolean {
        val sManga = SManga.create().apply {
            url = hit.url
            title = hit.title
        }
        return source.getChapterList(sManga).any { !it.url.startsWith("http", ignoreCase = true) }
    }

    fun dismissFallbackNotice() = _state.update { it.copy(fallbackNotice = null) }

    private suspend fun create(source: CatalogueSource, url: String, title: String, cover: String?): Long {
        val sManga = SManga.create().apply {
            this.url = url
            this.title = title
            thumbnail_url = cover?.ifBlank { null }
        }
        return networkToLocalManga.await(sManga.toDomainManga(source.id)).id
    }

    private companion object {
        const val MANGADEX_PKG = "eu.kanade.tachiyomi.extension.all.mangadex"
        const val MANGADEX_ENTRY = "mangadex"
    }
}
