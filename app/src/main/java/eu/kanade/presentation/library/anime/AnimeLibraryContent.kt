package eu.kanade.presentation.library.anime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.util.fastAny
import eu.kanade.core.preference.PreferenceMutableState
import eu.kanade.presentation.library.components.CollapsibleCategoryHeader
import eu.kanade.presentation.library.components.DownloadsBadge
import eu.kanade.presentation.library.components.EntryListItem
import eu.kanade.presentation.library.components.LanguageBadge
import eu.kanade.presentation.library.components.LibraryTabs
import eu.kanade.presentation.library.components.UnviewedBadge
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.library.anime.LibraryAnime
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.util.collectAsState
import kotlin.time.Duration.Companion.seconds

@Composable
fun AnimeLibraryContent(
    categories: List<Category>,
    searchQuery: String?,
    selection: List<LibraryAnime>,
    contentPadding: PaddingValues,
    currentPage: () -> Int,
    hasActiveFilters: Boolean,
    showPageTabs: Boolean,
    onChangeCurrentPage: (Int) -> Unit,
    onAnimeClicked: (Long) -> Unit,
    onContinueWatchingClicked: ((LibraryAnime) -> Unit)?,
    onToggleSelection: (LibraryAnime) -> Unit,
    onToggleRangeSelection: (LibraryAnime) -> Unit,
    onRefresh: (Category?) -> Boolean,
    onGlobalSearchClicked: () -> Unit,
    getNumberOfAnimeForCategory: (Category) -> Int?,
    getDisplayMode: (Int) -> PreferenceMutableState<LibraryDisplayMode>,
    getColumnsForOrientation: (Boolean) -> PreferenceMutableState<Int>,
    getAnimeLibraryForPage: (Int) -> List<AnimeLibraryItem>,
) {
    Column(
        modifier = Modifier.padding(
            top = contentPadding.calculateTopPadding(),
            start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
            end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
        ),
    ) {
        val context = LocalContext.current
        val collapsibleCategories by remember { context.appGraph.uiPreferences.collapsibleCategories }.collectAsState()
        val coercedCurrentPage = remember { currentPage().coerceIn(0, categories.lastIndex) }
        val pagerState = rememberPagerState(coercedCurrentPage) { categories.size }

        val scope = rememberCoroutineScope()
        var isRefreshing by remember(pagerState.currentPage) { mutableStateOf(false) }

        val notSelectionMode = selection.isEmpty()
        val onClickAnime = { anime: LibraryAnime ->
            if (notSelectionMode) {
                onAnimeClicked(anime.anime.id)
            } else {
                onToggleSelection(anime)
            }
        }

        if (collapsibleCategories && categories.size > 1) {
            val collapsedState = remember { mutableStateMapOf<Long, Boolean>() }
            LazyColumn(
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            ) {
                categories.forEachIndexed { pageIdx, category ->
                    val pageItems = getAnimeLibraryForPage(pageIdx)
                    val expanded = collapsedState[category.id] != true
                    item(key = "cat_header_${category.id}") {
                        CollapsibleCategoryHeader(
                            category = category,
                            count = getNumberOfAnimeForCategory(category) ?: pageItems.size,
                            expanded = expanded,
                            onToggle = { collapsedState[category.id] = expanded },
                        )
                    }
                    if (expanded) {
                        items(
                            items = pageItems,
                            key = { "cat_${category.id}_anime_${it.libraryAnime.id}" },
                        ) { libraryItem ->
                            val anime = libraryItem.libraryAnime.anime
                            EntryListItem(
                                isSelected = selection.fastAny { it.id == libraryItem.libraryAnime.id },
                                title = anime.title,
                                coverData = AnimeCover(
                                    animeId = anime.id,
                                    sourceId = anime.source,
                                    isAnimeFavorite = anime.favorite,
                                    url = anime.thumbnailUrl,
                                    lastModified = anime.coverLastModified,
                                ),
                                badge = {
                                    DownloadsBadge(count = libraryItem.downloadCount)
                                    UnviewedBadge(count = libraryItem.unseenCount)
                                    LanguageBadge(
                                        isLocal = libraryItem.isLocal,
                                        sourceLanguage = libraryItem.badges.sourceLanguage,
                                    )
                                },
                                onLongClick = { onToggleRangeSelection(libraryItem.libraryAnime) },
                                onClick = { onClickAnime(libraryItem.libraryAnime) },
                                onClickContinueViewing = if (onContinueWatchingClicked != null && libraryItem.unseenCount > 0) {
                                    { onContinueWatchingClicked(libraryItem.libraryAnime) }
                                } else {
                                    null
                                },
                                entries = 0,
                                containerHeight = 0,
                            )
                        }
                    }
                }
            }
            return@Column
        }

        if (showPageTabs && categories.size > 1) {
            LaunchedEffect(categories) {
                if (categories.size <= pagerState.currentPage) {
                    pagerState.scrollToPage(categories.size - 1)
                }
            }
            LibraryTabs(
                categories = categories,
                pagerState = pagerState,
                getNumberOfItemsForCategory = getNumberOfAnimeForCategory,
            ) { scope.launch { pagerState.animateScrollToPage(it) } }
        }

        PullRefresh(
            refreshing = isRefreshing,
            onRefresh = {
                val started = onRefresh(categories[currentPage()])
                if (!started) return@PullRefresh
                scope.launch {
                    // Fake refresh status but hide it after a second as it's a long running task
                    isRefreshing = true
                    delay(1.seconds)
                    isRefreshing = false
                }
            },
            enabled = notSelectionMode,
        ) {
            AnimeLibraryPager(
                state = pagerState,
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                hasActiveFilters = hasActiveFilters,
                selectedAnime = selection,
                searchQuery = searchQuery,
                onGlobalSearchClicked = onGlobalSearchClicked,
                getDisplayMode = getDisplayMode,
                getColumnsForOrientation = getColumnsForOrientation,
                getLibraryForPage = getAnimeLibraryForPage,
                onClickAnime = onClickAnime,
                onLongClickAnime = onToggleRangeSelection,
                onClickContinueWatching = onContinueWatchingClicked,
            )
        }

        LaunchedEffect(pagerState.currentPage) {
            onChangeCurrentPage(pagerState.currentPage)
        }
    }
}
