/*
 * Layout adapted from Neko (https://github.com/nekomangaorg/Neko), Apache License 2.0:
 * org.nekomanga.presentation.screens.library.LibraryScreenTopBar and LibraryButtonBar (search pill with
 * filter and overflow actions, a row of filter buttons, an empty state). Rewritten for this app: it reads
 * this app's own manga library (GetLibraryManga) instead of Neko's database, and it uses this app's cover grid.
 */
package eu.kanade.tachiyomi.ui.simple.neko

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.library.components.DownloadsBadge
import eu.kanade.presentation.library.components.EntryComfortableGridItem
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.library.components.UnviewedBadge
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.source.model.SManga
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen

/** The filters on the button row. Each one narrows the list; none picked shows everything. */
internal enum class NekoLibraryFilter(val label: dev.icerock.moko.resources.StringResource) {
    NOT_STARTED(TLMR.strings.neko_filter_not_started),
    IN_PROGRESS(TLMR.strings.neko_filter_in_progress),
    UNREAD(TLMR.strings.neko_filter_unread),
    READ(TLMR.strings.neko_filter_read),
    COMPLETED(TLMR.strings.neko_filter_completed),
    ONGOING(TLMR.strings.neko_filter_ongoing),
    BOOKMARKED(TLMR.strings.neko_filter_bookmarked),
    ;

    fun matches(item: LibraryManga): Boolean = when (this) {
        NOT_STARTED -> item.readCount == 0L
        IN_PROGRESS -> item.readCount > 0L && item.unreadCount > 0L
        UNREAD -> item.unreadCount > 0L
        READ -> item.totalChapters > 0L && item.unreadCount == 0L
        COMPLETED -> item.manga.status == SManga.COMPLETED.toLong()
        ONGOING -> item.manga.status != SManga.COMPLETED.toLong()
        BOOKMARKED -> item.hasBookmarks
    }
}

@Composable
fun NekoLibraryTab() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val graph = remember { context.appGraph }

    val library by remember { graph.getLibraryManga.subscribe() }.collectAsState(initial = emptyList())
    val categories by remember { graph.getMangaCategories.subscribe() }.collectAsState(initial = emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var groupByCategory by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(setOf<String>()) }

    // The library repository returns one row per manga and category; show each manga once when not grouping
    val visible = remember(library, query, picked) {
        val filters = picked.map { NekoLibraryFilter.valueOf(it) }
        library.filter { item ->
            (query.isBlank() || item.manga.title.contains(query.trim(), ignoreCase = true)) &&
                filters.all { it.matches(item) }
        }
    }
    val badges = remember { graph.mangaDownloadManager }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        NekoSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(TLMR.strings.neko_library_search),
            actions = {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { groupByCategory = !groupByCategory }) {
                    Icon(Icons.Outlined.Tune, contentDescription = stringResource(TLMR.strings.neko_group_by))
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(TLMR.strings.neko_menu_update_library)) },
                            onClick = {
                                menu = false
                                MangaLibraryUpdateJob.startNow(context)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(TLMR.strings.neko_menu_more)) },
                            onClick = {
                                menu = false
                                navigator.push(eu.kanade.tachiyomi.ui.home.TopLevelRoute.More)
                            },
                        )
                    }
                }
            },
        )
        NekoFilterRow(
            groupByCategory = groupByCategory,
            onGroupBy = { groupByCategory = it },
            picked = picked,
            onToggle = { f, on -> picked = if (on) picked + f.name else picked - f.name },
        )

        if (visible.isEmpty()) {
            EmptyScreen(message = stringResource(TLMR.strings.neko_library_empty))
        } else {
            LazyLibraryGrid(columns = 0, contentPadding = PaddingValues(0.dp)) {
                if (groupByCategory) {
                    val byCategory = visible.groupBy { it.category }
                    categories.filter { byCategory.containsKey(it.id) }.forEach { category ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = category.name.ifBlank { stringResource(TLMR.strings.neko_group_none) },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            )
                        }
                        items(byCategory.getValue(category.id), key = { "c${category.id}-${it.id}" }) {
                            NekoLibraryItem(it, badges.getDownloadCount(it.manga)) {
                                navigator.push(MangaRoute(it.id))
                            }
                        }
                    }
                } else {
                    items(visible.distinctBy { it.id }, key = { it.id }) {
                        NekoLibraryItem(it, badges.getDownloadCount(it.manga)) {
                            navigator.push(MangaRoute(it.id))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NekoLibraryItem(item: LibraryManga, downloads: Int, onClick: () -> Unit) {
    val manga = item.manga
    EntryComfortableGridItem(
        title = manga.title,
        coverData = MangaCover(
            mangaId = manga.id,
            sourceId = manga.source,
            isMangaFavorite = manga.favorite,
            url = manga.thumbnailUrl,
            lastModified = manga.coverLastModified,
        ),
        coverBadgeStart = {
            DownloadsBadge(count = downloads)
            UnviewedBadge(count = item.unreadCount)
        },
        onClick = onClick,
        onLongClick = {},
    )
}

/** The rounded search field with trailing actions, like the bar at the top of Neko's library. */
@Composable
internal fun NekoSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    actions: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .height(56.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(modifier = Modifier.weight(1f).padding(horizontal = 16.dp)) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        actions()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NekoFilterRow(
    groupByCategory: Boolean,
    onGroupBy: (Boolean) -> Unit,
    picked: Set<String>,
    onToggle: (NekoLibraryFilter, Boolean) -> Unit,
) {
    var groupMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FilledTonalButton(onClick = { groupMenu = true }) {
                Text(stringResource(TLMR.strings.neko_group_by))
            }
            DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(TLMR.strings.neko_group_none)) },
                    onClick = { groupMenu = false; onGroupBy(false) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(TLMR.strings.neko_group_category)) },
                    onClick = { groupMenu = false; onGroupBy(true) },
                )
            }
        }
        NekoLibraryFilter.entries.forEach { filter ->
            val on = filter.name in picked
            ToggleButton(checked = on, onCheckedChange = { onToggle(filter, it) }) {
                Text(stringResource(filter.label))
            }
        }
    }
}
