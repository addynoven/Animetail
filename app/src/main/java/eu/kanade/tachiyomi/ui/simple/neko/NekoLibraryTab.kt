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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import eu.kanade.presentation.library.components.AnimeComfortableGridItem
import eu.kanade.presentation.library.components.EntryComfortableGridItem
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.library.components.UnviewedBadge
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.data.library.anime.AnimeLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import eu.kanade.tachiyomi.source.model.SManga
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.AnimeRoute
import mihon.core.navigation.MangaRoute
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState as collectPref
import tachiyomi.presentation.core.screens.EmptyScreen

/** One library entry of any type, reduced to what the Simple library grid and its filters need. */
internal data class NekoLibraryRow(
    val kind: NekoLibraryType,
    val id: Long,
    val title: String,
    val mangaCover: MangaCover?,
    val animeCover: AnimeCover?,
    val unread: Long,
    val read: Long,
    val total: Long,
    val completed: Boolean,
    val hasBookmarks: Boolean,
    val categoryName: String,
    val downloads: Int,
)

/** The type switch on the filter row. [ALL] shows every enabled type. */
internal enum class NekoLibraryType(val label: dev.icerock.moko.resources.StringResource) {
    ALL(TLMR.strings.neko_type_all),
    MANGA(TLMR.strings.neko_type_manga),
    ANIME(TLMR.strings.neko_type_anime),
    NOVEL(TLMR.strings.label_novels),
}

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

    fun matches(item: NekoLibraryRow): Boolean = when (this) {
        NOT_STARTED -> item.read == 0L
        IN_PROGRESS -> item.read > 0L && item.unread > 0L
        UNREAD -> item.unread > 0L
        READ -> item.total > 0L && item.unread == 0L
        COMPLETED -> item.completed
        ONGOING -> !item.completed
        BOOKMARKED -> item.hasBookmarks
    }
}

@Composable
fun NekoLibraryTab() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val graph = remember { context.appGraph }

    val modePreferences = remember { graph.modePreferences }
    val visibility by remember { modePreferences.visibilityFlow() }
        .collectAsState(initial = remember { modePreferences.visibility() })
    val showManga by modePreferences.showManga.collectPref()

    val mangaLibrary by remember { graph.getLibraryManga.subscribe() }.collectAsState(initial = emptyList())
    val animeLibrary by remember { graph.getLibraryAnime.subscribe() }.collectAsState(initial = emptyList())
    val mangaCategories by remember { graph.getMangaCategories.subscribe() }.collectAsState(initial = emptyList())
    val animeCategories by remember { graph.getAnimeCategories.subscribe() }.collectAsState(initial = emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var groupByCategory by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(setOf<String>()) }
    var type by rememberSaveable { mutableStateOf(NekoLibraryType.ALL) }

    val mangaDownloads = remember { graph.mangaDownloadManager }
    val animeDownloads = remember { graph.animeDownloadManager }

    val showMangaType = showManga && visibility.manga
    val showNovels = visibility.novels
    val showAnime = visibility.anime
    val offered = buildList {
        if (showMangaType) add(NekoLibraryType.MANGA)
        if (showAnime) add(NekoLibraryType.ANIME)
        if (showNovels) add(NekoLibraryType.NOVEL)
    }
    val activeType = if (type == NekoLibraryType.ALL || type in offered) type else NekoLibraryType.ALL

    // Every in-library entry of the enabled types, one row per entry (the repository returns one row per category)
    val rows = remember(mangaLibrary, animeLibrary, mangaCategories, animeCategories, showMangaType, showNovels, showAnime) {
        val mangaCategoryNames = mangaCategories.associate { it.id to it.name }
        val animeCategoryNames = animeCategories.associate { it.id to it.name }
        buildList {
            mangaLibrary.forEach { item ->
                val manga = item.manga
                val novel = LnReaderNovelSource.isLnReaderId(manga.source)
                if (if (novel) showNovels else showMangaType) {
                    add(
                        NekoLibraryRow(
                            kind = if (novel) NekoLibraryType.NOVEL else NekoLibraryType.MANGA,
                            id = item.id,
                            title = manga.title,
                            animeCover = null,
                            mangaCover = MangaCover(
                                mangaId = manga.id,
                                sourceId = manga.source,
                                isMangaFavorite = manga.favorite,
                                url = manga.thumbnailUrl,
                                lastModified = manga.coverLastModified,
                            ),
                            unread = item.unreadCount,
                            read = item.readCount,
                            total = item.totalChapters,
                            completed = manga.status == SManga.COMPLETED.toLong(),
                            hasBookmarks = item.hasBookmarks,
                            categoryName = mangaCategoryNames[item.category].orEmpty(),
                            downloads = mangaDownloads.getDownloadCount(manga),
                        ),
                    )
                }
            }
            if (showAnime) {
                animeLibrary.forEach { item ->
                    val anime = item.anime
                    add(
                        NekoLibraryRow(
                            kind = NekoLibraryType.ANIME,
                            id = item.id,
                            title = anime.title,
                            mangaCover = null,
                            animeCover = AnimeCover(
                                animeId = anime.id,
                                sourceId = anime.source,
                                isAnimeFavorite = anime.favorite,
                                url = anime.thumbnailUrl,
                                lastModified = anime.coverLastModified,
                            ),
                            unread = item.unseenCount,
                            read = item.seenCount,
                            total = item.totalCount,
                            completed = anime.status == SAnime.COMPLETED.toLong(),
                            hasBookmarks = item.hasBookmarks,
                            categoryName = animeCategoryNames[item.category].orEmpty(),
                            downloads = animeDownloads.getDownloadCount(anime),
                        ),
                    )
                }
            }
        }
    }

    val visible = remember(rows, query, picked, activeType) {
        val filters = picked.map { NekoLibraryFilter.valueOf(it) }
        rows.filter { item ->
            (activeType == NekoLibraryType.ALL || item.kind == activeType) &&
                (query.isBlank() || item.title.contains(query.trim(), ignoreCase = true)) &&
                filters.all { it.matches(item) }
        }
    }

    val open: (NekoLibraryRow) -> Unit = { row ->
        navigator.push(if (row.kind == NekoLibraryType.ANIME) AnimeRoute(row.id) else MangaRoute(row.id))
    }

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
                                if (showMangaType || showNovels) MangaLibraryUpdateJob.startNow(context)
                                if (showAnime) AnimeLibraryUpdateJob.startNow(context)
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
            types = if (offered.size > 1) listOf(NekoLibraryType.ALL) + offered else emptyList(),
            type = activeType,
            onType = { type = it },
            picked = picked,
            onToggle = { f, on -> picked = if (on) picked + f.name else picked - f.name },
        )

        if (visible.isEmpty()) {
            EmptyScreen(message = stringResource(TLMR.strings.neko_library_empty))
        } else {
            LazyLibraryGrid(columns = 0, contentPadding = PaddingValues(0.dp)) {
                if (groupByCategory) {
                    visible.groupBy { it.categoryName }.forEach { (name, group) ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = name.ifBlank { stringResource(TLMR.strings.neko_group_none) },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            )
                        }
                        items(group, key = { "c$name-${it.kind}-${it.id}" }) { NekoLibraryItem(it) { open(it) } }
                    }
                } else {
                    items(visible.distinctBy { it.animeCover != null to it.id }, key = { "${it.animeCover != null}-${it.id}" }) {
                        NekoLibraryItem(it) { open(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NekoLibraryItem(item: NekoLibraryRow, onClick: () -> Unit) {
    val badges: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        DownloadsBadge(count = item.downloads)
        UnviewedBadge(count = item.unread)
    }
    if (item.animeCover != null) {
        AnimeComfortableGridItem(
            title = item.title,
            coverData = item.animeCover,
            coverBadgeStart = badges,
            onClick = onClick,
            onLongClick = {},
        )
    } else {
        EntryComfortableGridItem(
            title = item.title,
            coverData = item.mangaCover!!,
            coverBadgeStart = badges,
            onClick = onClick,
            onLongClick = {},
        )
    }
}

/** The rounded search field with trailing actions, like the bar at the top of Neko's library. */
@Composable
internal fun NekoSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    actions: @Composable () -> Unit,
    onSearch: (() -> Unit)? = null,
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
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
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
    types: List<NekoLibraryType>,
    type: NekoLibraryType,
    onType: (NekoLibraryType) -> Unit,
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
        types.forEach { option ->
            FilterChip(
                selected = option == type,
                onClick = { onType(option) },
                label = { Text(stringResource(option.label)) },
            )
        }
        NekoLibraryFilter.entries.forEach { filter ->
            val on = filter.name in picked
            ToggleButton(checked = on, onCheckedChange = { onToggle(filter, it) }) {
                Text(stringResource(filter.label))
            }
        }
    }
}
