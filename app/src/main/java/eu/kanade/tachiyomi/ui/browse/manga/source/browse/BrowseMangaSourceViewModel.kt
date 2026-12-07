package eu.kanade.tachiyomi.ui.browse.manga.source.browse

import android.content.res.Configuration
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.core.preference.asState
import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.anime.interactor.InsertSavedSearch
import eu.kanade.domain.source.manga.interactor.GetMangaIncognitoState
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.manga.interactor.AddMangaTracks
import eu.kanade.tachiyomi.data.cache.MangaCoverCache
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.util.removeCovers
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import dev.icerock.moko.resources.StringResource
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.items.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.anime.interactor.DeleteSavedSearchById
import tachiyomi.domain.source.anime.interactor.GetSavedSearchBySourceId
import tachiyomi.domain.source.anime.interactor.InsertFeedSavedSearch
import tachiyomi.domain.source.anime.model.FeedSavedSearch
import tachiyomi.domain.source.anime.model.SavedSearch
import tachiyomi.domain.source.manga.interactor.GetRemoteManga
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.i18n.tail.TLMR
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import eu.kanade.tachiyomi.source.model.Filter as SourceModelFilter

@AssistedInject
class BrowseMangaSourceViewModel(
    @Assisted private val sourceId: Long,
    @Assisted listingQuery: String?,
    private val sourceManager: MangaSourceManager,
    sourcePreferences: SourcePreferences,
    private val libraryPreferences: LibraryPreferences,
    private val coverCache: MangaCoverCache,
    private val getRemoteManga: GetRemoteManga,
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga,
    private val getCategories: GetMangaCategories,
    private val setMangaCategories: SetMangaCategories,
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags,
    private val getManga: GetManga,
    private val networkToLocalManga: NetworkToLocalManga,
    private val updateManga: UpdateManga,
    private val addTracks: AddMangaTracks,
    getIncognitoState: GetMangaIncognitoState,
    private val getSavedSearchBySourceId: GetSavedSearchBySourceId,
    private val insertSavedSearch: InsertSavedSearch,
    private val deleteSavedSearchById: DeleteSavedSearchById,
    private val insertFeedSavedSearch: InsertFeedSavedSearch,
) : ViewModel() {

    val state: StateFlow<BrowseMangaSourceViewModel.State>
        field = MutableStateFlow<BrowseMangaSourceViewModel.State>(State(Listing.valueOf(listingQuery)))

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(sourceId: Long, listingQuery: String?): BrowseMangaSourceViewModel
    }

    var displayMode by sourcePreferences.sourceDisplayMode.asState(viewModelScope)

    private val source: MangaSource? get() = state.value.source

    init {
        viewModelScope.launchIO {
            val source = sourceManager.getOrStub(sourceId)

            if (source is CatalogueSource) {
                state.update {
                    var query: String? = null
                    var listing = it.listing

                    if (listing is Listing.Search) {
                        query = listing.query
                        listing = Listing.Search(query, source.getFilterList())
                    }

                    it.copy(
                        source = source,
                        listing = listing,
                        filters = source.getFilterList(),
                        toolbarQuery = query,
                    )
                }
            } else {
                state.update { it.copy(source = source) }
            }

            if (!getIncognitoState.await(source.id)) {
                sourcePreferences.lastUsedSource.set(source.id)
            }
        }
        getSavedSearchBySourceId.subscribe(sourceId)
            .onEach { list ->
                val sorted = list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, SavedSearch::name))
                    .toImmutableList()
                state.update { it.copy(savedSearches = sorted) }
            }
            .launchIn(viewModelScope)
    }

    /**
     * Flow of Pager flow tied to [State.listing]
     */
    private val hideInLibraryItems = sourcePreferences.hideInLibraryItems.get()
    val mangaPagerFlowFlow = state.map { it.source to it.listing }
        .filter { (source, _) -> source != null }
        .map { (_, listing) -> listing }
        .distinctUntilChanged()
        .map { listing ->
            Pager(PagingConfig(pageSize = 25)) {
                getRemoteManga.subscribe(sourceId, listing.query ?: "", listing.filters)
            }.flow.map { pagingData ->
                pagingData.map {
                    val localManga = networkToLocalManga.await(it.toDomainManga(sourceId))
                    getManga.subscribe(localManga.url, localManga.source)
                        .filterNotNull()
                        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), localManga)
                }
                    .filter { !hideInLibraryItems || !it.value.favorite }
            }
                .cachedIn(viewModelScope)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyFlow())

    fun getColumnsPreference(orientation: Int): GridCells {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val columns = if (isLandscape) {
            libraryPreferences.mangaLandscapeColumns
        } else {
            libraryPreferences.mangaPortraitColumns
        }.get()
        return if (columns == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(columns)
    }

    // returns the number from the size slider
    fun getColumnsPreferenceForCurrentOrientation(orientation: Int): Int {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        return if (isLandscape) {
            libraryPreferences.mangaLandscapeColumns
        } else {
            libraryPreferences.mangaPortraitColumns
        }.get()
    }

    fun resetFilters() {
        val source = (source as? CatalogueSource) ?: return
        state.update { it.copy(filters = source.getFilterList()) }
    }

    fun setListing(listing: Listing) {
        state.update { it.copy(listing = listing, toolbarQuery = null) }
    }

    fun setFilters(filters: FilterList) {
        if (source !is CatalogueSource) return

        state.update {
            it.copy(
                filters = filters,
            )
        }
    }

    fun search(query: String? = null, filters: FilterList? = null) {
        if (source !is CatalogueSource) return

        val input = state.value.listing as? Listing.Search
            ?: Listing.Search(query = null, filters = source?.getFilterList() ?: FilterList())

        state.update {
            it.copy(
                listing = input.copy(
                    query = query ?: input.query,
                    filters = filters ?: input.filters,
                ),
                toolbarQuery = query ?: input.query,
            )
        }
    }

    fun searchGenre(genreName: String) {
        val defaultFilters = (source as? CatalogueSource)?.getFilterList() ?: return
        var genreExists = false

        filter@ for (sourceFilter in defaultFilters) {
            if (sourceFilter is SourceModelFilter.Group<*>) {
                for (filter in sourceFilter.state) {
                    if (filter is SourceModelFilter<*> && filter.name.equals(genreName, true)) {
                        when (filter) {
                            is SourceModelFilter.TriState -> filter.state = 1
                            is SourceModelFilter.CheckBox -> filter.state = true
                            else -> {}
                        }
                        genreExists = true
                        break@filter
                    }
                }
            } else if (sourceFilter is SourceModelFilter.Select<*>) {
                val index = sourceFilter.values.filterIsInstance<String>()
                    .indexOfFirst { it.equals(genreName, true) }

                if (index != -1) {
                    sourceFilter.state = index
                    genreExists = true
                    break
                }
            }
        }

        state.update {
            val listing = if (genreExists) {
                Listing.Search(query = null, filters = defaultFilters)
            } else {
                Listing.Search(query = genreName, filters = defaultFilters)
            }
            it.copy(
                filters = defaultFilters,
                listing = listing,
                toolbarQuery = listing.query,
            )
        }
    }

    /**
     * Adds or removes a manga from the library.
     *
     * @param manga the manga to update.
     */
    fun changeMangaFavorite(manga: Manga) {
        viewModelScope.launch {
            val update = if (manga.favorite) {
                manga.removeCovers(coverCache)
                MangaUpdate(manga.id) { favoriteAt = null }
            } else {
                setMangaDefaultChapterFlags.await(manga)
                addTracks.bindEnhancedTrackers(manga, sourceManager.getOrStub(manga.source))
                MangaUpdate(manga.id) { favoriteAt = Clock.System.now().toEpochMilliseconds() }
            }

            updateManga.await(update)
        }
    }

    fun addFavorite(manga: Manga) {
        viewModelScope.launch {
            val categories = getCategories()
            val defaultCategoryId = libraryPreferences.defaultCategory.get()
            val defaultCategory = categories.find { it.id == defaultCategoryId.toLong() }

            when {
                // Default category set
                defaultCategory != null -> {
                    moveMangaToCategories(manga, defaultCategory)

                    changeMangaFavorite(manga)
                }

                // Automatic 'Default' or no categories
                defaultCategoryId == 0 || categories.isEmpty() -> {
                    moveMangaToCategories(manga)

                    changeMangaFavorite(manga)
                }

                // Choose a category
                else -> {
                    val preselectedIds = getCategories.await(manga.id).map { it.id }
                    setDialog(
                        Dialog.ChangeMangaCategory(
                            manga,
                            categories.mapAsCheckboxState { it.id in preselectedIds },
                        ),
                    )
                }
            }
        }
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.subscribe()
            .firstOrNull()
            ?.filterNot { it.isSystemCategory }
            .orEmpty()
    }

    suspend fun getDuplicateLibraryManga(manga: Manga): Manga? {
        return getDuplicateLibraryManga.await(manga).getOrNull(0)
    }

    private fun moveMangaToCategories(manga: Manga, vararg categories: Category) {
        moveMangaToCategories(manga, categories.filter { it.id != 0L }.map { it.id })
    }

    fun moveMangaToCategories(manga: Manga, categoryIds: List<Long>) {
        viewModelScope.launchIO {
            setMangaCategories.await(
                mangaId = manga.id,
                categoryIds = categoryIds.toList(),
            )
        }
    }

    fun openFilterSheet() {
        setDialog(Dialog.Filter)
    }

    fun showMigrateDialog(currentMangaId: Long, target: Manga) {
        viewModelScope.launch {
            val currentManga = getManga.await(currentMangaId) ?: return@launch
            setDialog(Dialog.Migrate(newManga = target, oldManga = currentManga))
        }
    }

    fun setDialog(dialog: Dialog?) {
        state.update { it.copy(dialog = dialog) }
    }

    fun setToolbarQuery(query: String?) {
        state.update { it.copy(toolbarQuery = query) }
    }

    fun toggleSelectionMode(newMode: Boolean? = null) {
        state.update {
            val mode = newMode ?: !it.selectionMode
            it.copy(
                selectionMode = mode,
                selection = if (mode) it.selection else emptySet(),
            )
        }
    }

    fun toggleSelection(mangaId: Long) {
        state.update {
            val next = if (mangaId in it.selection) it.selection - mangaId else it.selection + mangaId
            it.copy(selection = next, selectionMode = next.isNotEmpty() || it.selectionMode)
        }
    }

    fun selectAll(ids: List<Long>) {
        state.update { it.copy(selection = it.selection + ids, selectionMode = true) }
    }

    fun reverseSelection(ids: List<Long>) {
        state.update {
            val next = ids.filterNot { id -> id in it.selection }.toSet()
            it.copy(selection = next)
        }
    }

    fun bulkAddToLibrary(loadedManga: List<Manga>) {
        val selectedIds = state.value.selection
        if (selectedIds.isEmpty()) return
        val targets = loadedManga.filter { it.id in selectedIds && !it.favorite }
        state.update { it.copy(isBulkRunning = true) }
        viewModelScope.launchIO {
            try {
                val categories = getCategories()
                val defaultCategoryId = libraryPreferences.defaultCategory.get()
                val defaultCategory = categories.find { it.id == defaultCategoryId.toLong() }
                targets.forEach { manga ->
                    if (defaultCategory != null) {
                        moveMangaToCategories(manga, defaultCategory)
                    } else {
                        moveMangaToCategories(manga)
                    }
                    setMangaDefaultChapterFlags.await(manga)
                    addTracks.bindEnhancedTrackers(manga, sourceManager.getOrStub(manga.source))
                    updateManga.await(MangaUpdate(manga.id) { favoriteAt = Clock.System.now().toEpochMilliseconds() })
                }
            } finally {
                state.update { it.copy(isBulkRunning = false, selectionMode = false, selection = emptySet()) }
            }
        }
    }

    sealed class Listing(open val query: String?, open val filters: FilterList) {
        data object Popular : Listing(query = GetRemoteManga.QUERY_POPULAR, filters = FilterList())
        data object Latest : Listing(query = GetRemoteManga.QUERY_LATEST, filters = FilterList())
        data class Search(
            override val query: String?,
            override val filters: FilterList,
            val savedSearchId: Long? = null,
        ) : Listing(
            query = query,
            filters = filters,
        )

        companion object {
            fun valueOf(query: String?): Listing {
                return when (query) {
                    GetRemoteManga.QUERY_POPULAR -> Popular
                    GetRemoteManga.QUERY_LATEST -> Latest
                    else -> Search(query = query, filters = FilterList()) // filters are filled in later
                }
            }
        }
    }

    fun onSaveSearch() {
        val names = state.value.savedSearches.map { it.name }.toImmutableList()
        setDialog(Dialog.CreateSavedSearch(names))
    }

    fun saveSearch(name: String) {
        val source = source as? CatalogueSource ?: return
        viewModelScope.launchNonCancellable {
            val query = state.value.toolbarQuery?.takeUnless {
                it.isBlank() || it == GetRemoteManga.QUERY_POPULAR || it == GetRemoteManga.QUERY_LATEST
            }?.trim()
            val filterList = state.value.filters.ifEmpty { source.getFilterList() }
            insertSavedSearch.await(
                SavedSearch(
                    id = -1,
                    source = source.id,
                    name = name.trim(),
                    query = query,
                    filtersJson = runCatching {
                        MangaFilterSerializer.serialize(filterList).ifEmpty { null }?.let { Json.encodeToString(it) }
                    }.getOrNull(),
                ),
            )
        }
    }

    fun onSavedSearch(search: SavedSearch, onToast: (StringResource) -> Unit) {
        val source = source as? CatalogueSource ?: return
        viewModelScope.launchIO {
            val filters = source.getFilterList()
            val decoded = search.filtersJson?.let { raw ->
                runCatching {
                    val arr = Json.decodeFromString<JsonArray>(raw)
                    MangaFilterSerializer.deserialize(filters, arr)
                    filters
                }.getOrNull()
            }
            if (decoded == null && search.filtersJson != null && filters.isNotEmpty()) {
                withUIContext { onToast(TLMR.strings.save_search_invalid) }
                return@launchIO
            }
            setDialog(null)
            val resolved = decoded ?: filters
            state.update {
                it.copy(
                    listing = Listing.Search(
                        query = search.query,
                        filters = resolved,
                        savedSearchId = search.id,
                    ),
                    filters = resolved,
                    toolbarQuery = search.query,
                )
            }
        }
    }

    fun onSavedSearchPress(search: SavedSearch) {
        setDialog(Dialog.DeleteSavedSearch(search.id, search.name))
    }

    fun deleteSearch(savedSearchId: Long) {
        viewModelScope.launchNonCancellable {
            deleteSavedSearchById.await(savedSearchId)
        }
    }

    fun updateSavedSearch(search: SavedSearch, onDone: (StringResource) -> Unit) {
        val source = source as? CatalogueSource ?: return
        viewModelScope.launchNonCancellable {
            val query = state.value.toolbarQuery?.takeUnless {
                it.isBlank() || it == GetRemoteManga.QUERY_POPULAR || it == GetRemoteManga.QUERY_LATEST
            }?.trim()
            val filterList = state.value.filters.ifEmpty { source.getFilterList() }
            deleteSavedSearchById.await(search.id)
            insertSavedSearch.await(
                SavedSearch(
                    id = -1,
                    source = source.id,
                    name = search.name,
                    query = query,
                    filtersJson = runCatching {
                        MangaFilterSerializer.serialize(filterList).ifEmpty { null }?.let { Json.encodeToString(it) }
                    }.getOrNull(),
                ),
            )
            withUIContext { onDone(TLMR.strings.saved_search_updated) }
        }
    }

    fun addSavedSearchToFeed(search: SavedSearch, onDone: (StringResource) -> Unit) {
        viewModelScope.launchNonCancellable {
            insertFeedSavedSearch.await(
                FeedSavedSearch(
                    id = -1,
                    source = sourceId,
                    savedSearch = search.id,
                    global = true,
                    feedOrder = 0,
                ),
            )
            withUIContext { onDone(TLMR.strings.saved_search_added_to_feed) }
        }
    }

    sealed interface Dialog {
        data object Filter : Dialog
        data class RemoveManga(val manga: Manga) : Dialog
        data class AddDuplicateManga(val manga: Manga, val duplicate: Manga) : Dialog
        data class ChangeMangaCategory(
            val manga: Manga,
            val initialSelection: List<CheckboxState.State<Category>>,
        ) : Dialog
        data class Migrate(val newManga: Manga, val oldManga: Manga) : Dialog
        data class CreateSavedSearch(val currentSavedSearches: ImmutableList<String>) : Dialog
        data class DeleteSavedSearch(val idToDelete: Long, val name: String) : Dialog
    }

    @Immutable
    data class State(
        val listing: Listing,
        val source: MangaSource? = null,
        val filters: FilterList = FilterList(),
        val toolbarQuery: String? = null,
        val dialog: Dialog? = null,
        val savedSearches: ImmutableList<SavedSearch> = persistentListOf(),
        val selectionMode: Boolean = false,
        val selection: Set<Long> = emptySet(),
        val isBulkRunning: Boolean = false,
    ) {
        val isUserQuery get() = listing is Listing.Search && !listing.query.isNullOrEmpty()
    }
}
