package eu.kanade.presentation.browse.manga.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import eu.kanade.presentation.browse.BrowseSourceLoadingItem
import eu.kanade.presentation.browse.InLibraryBadge
import eu.kanade.presentation.library.components.CommonEntryItemDefaults
import eu.kanade.presentation.library.components.EntryListItem
import kotlinx.coroutines.flow.StateFlow
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.presentation.core.components.VerticalFastScroller
import tachiyomi.presentation.core.util.plus

@Composable
fun BrowseMangaSourceList(
    mangaList: LazyPagingItems<StateFlow<Manga>>,
    entries: Int,
    topBarHeight: Int,
    contentPadding: PaddingValues,
    onMangaClick: (Manga) -> Unit,
    onMangaLongClick: (Manga) -> Unit,
    fastScrollerEnabled: Boolean = false,
    selection: Set<Long> = emptySet(),
) {
    val sourceListState = rememberLazyListState()
    BoxWithConstraints {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { this@BoxWithConstraints.maxHeight.roundToPx() }

        VerticalFastScroller(
            listState = sourceListState,
            thumbAllowed = { fastScrollerEnabled },
            topContentPadding = contentPadding.calculateTopPadding(),
        ) {
            LazyColumn(
                state = sourceListState,
                contentPadding = contentPadding + PaddingValues(vertical = 8.dp),
            ) {
                item {
                    if (mangaList.loadState.prepend is LoadState.Loading) {
                        BrowseSourceLoadingItem()
                    }
                }

                items(count = mangaList.itemCount) { index ->
                    val manga by mangaList[index]?.collectAsState() ?: return@items
                    BrowseMangaSourceListItem(
                        manga = manga,
                        onClick = { onMangaClick(manga) },
                        onLongClick = { onMangaLongClick(manga) },
                        entries = entries,
                        containerHeight = containerHeightPx - topBarHeight,
                        isSelected = manga.id in selection,
                    )
                }

                item {
                    if (mangaList.loadState.refresh is LoadState.Loading ||
                        mangaList.loadState.append is LoadState.Loading
                    ) {
                        BrowseSourceLoadingItem()
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseMangaSourceListItem(
    manga: Manga,
    onClick: () -> Unit = {},
    onLongClick: () -> Unit = onClick,
    entries: Int,
    containerHeight: Int,
    isSelected: Boolean = false,
) {
    EntryListItem(
        title = manga.title,
        coverData = MangaCover(
            mangaId = manga.id,
            sourceId = manga.source,
            isMangaFavorite = manga.favorite,
            url = manga.thumbnailUrl,
            lastModified = manga.coverLastModified,
        ),
        coverAlpha = if (manga.favorite) CommonEntryItemDefaults.BrowseFavoriteCoverAlpha else 1f,
        badge = {
            InLibraryBadge(enabled = manga.favorite)
        },
        isSelected = isSelected,
        onLongClick = onLongClick,
        onClick = onClick,
        entries = entries,
        containerHeight = containerHeight,
    )
}
