/*
 * Layout adapted from Neko (https://github.com/nekomangaorg/Neko), Apache License 2.0:
 * org.nekomanga.presentation.screens.FeedScreen / feed.FeedPage (search pill on top, a floating
 * "Summary | History | Updates" pill, a summary page of cover rows). Rewritten on this app's history and
 * updates data; the History and Updates pages are this app's own screens.
 */
package eu.kanade.tachiyomi.ui.simple.neko

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import androidx.compose.material3.FilterChip
import eu.kanade.tachiyomi.ui.history.anime.animeHistoryTab
import eu.kanade.tachiyomi.ui.updates.anime.animeUpdatesTab
import eu.kanade.tachiyomi.ui.history.manga.MangaHistoryViewModel
import eu.kanade.tachiyomi.ui.history.manga.mangaHistoryTab
import eu.kanade.tachiyomi.ui.updates.manga.mangaUpdatesTab
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen

private enum class NekoFeedPage { SUMMARY, HISTORY, UPDATES }

@Composable
fun NekoFeedTab() {
    val context = LocalContext.current
    val historyViewModel = metroViewModel<MangaHistoryViewModel>()
    val historyState by historyViewModel.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(NekoFeedPage.SUMMARY) }
    val snackbar = remember { SnackbarHostState() }
    val modePreferences = remember { context.appGraph.modePreferences }
    val visibility by remember { modePreferences.visibilityFlow() }
        .collectAsState(initial = remember { modePreferences.visibility() })
    val showAnime = visibility.anime
    var animeChosen by rememberSaveable { mutableStateOf(false) }
    val anime = animeChosen && showAnime

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Column(Modifier.fillMaxSize()) {
            NekoSearchBar(
                query = historyState.searchQuery.orEmpty(),
                onQueryChange = historyViewModel::updateSearchQuery,
                placeholder = stringResource(TLMR.strings.neko_feed_search),
                actions = {},
            )
            Box(Modifier.weight(1f)) {
                val padding = PaddingValues(bottom = 72.dp)
                when (page) {
                    NekoFeedPage.SUMMARY -> NekoFeedSummary(historyState.searchQuery.orEmpty())
                    else -> Column(Modifier.fillMaxSize()) {
                        // History and updates of anime come from their own screens, behind a small switch
                        if (showAnime) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = !anime,
                                    onClick = { animeChosen = false },
                                    label = { Text(stringResource(TLMR.strings.neko_type_manga)) },
                                )
                                FilterChip(
                                    selected = anime,
                                    onClick = { animeChosen = true },
                                    label = { Text(stringResource(TLMR.strings.neko_type_anime)) },
                                )
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            val tab = when {
                                page == NekoFeedPage.HISTORY && anime -> animeHistoryTab(context, fromMore = false)
                                page == NekoFeedPage.HISTORY -> mangaHistoryTab(context, fromMore = false)
                                anime -> animeUpdatesTab(context, fromMore = false)
                                else -> mangaUpdatesTab(context, fromMore = false)
                            }
                            tab.content(padding, snackbar)
                        }
                    }
                }
            }
        }
        NekoPill(
            items = NekoFeedPage.entries,
            selected = page,
            onSelect = { page = it },
            label = {
                stringResource(
                    when (it) {
                        NekoFeedPage.SUMMARY -> TLMR.strings.neko_feed_summary
                        NekoFeedPage.HISTORY -> TLMR.strings.neko_feed_history
                        NekoFeedPage.UPDATES -> TLMR.strings.neko_feed_updates
                    },
                )
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        )
    }
}

/** Continue reading and the latest updates as two rows of covers. */
@Composable
private fun NekoFeedSummary(query: String) {
    val graph = LocalContext.current.appGraph
    val navigator = LocalNavigator.current
    val history by remember { graph.getMangaHistory.subscribe(query) }.collectAsState(initial = emptyList())
    val updates by remember {
        graph.getMangaUpdates.subscribe(false, System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
    }.collectAsState(initial = emptyList())

    val reading = history.distinctBy { it.mangaId }.take(20)
    val latest = updates
        .filter { query.isBlank() || it.mangaTitle.contains(query, ignoreCase = true) }
        .distinctBy { it.mangaId }.take(20)

    if (reading.isEmpty() && latest.isEmpty()) {
        EmptyScreen(message = stringResource(TLMR.strings.neko_feed_empty))
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 72.dp)) {
        if (reading.isNotEmpty()) {
            item { NekoFeedHeader(stringResource(TLMR.strings.neko_feed_continue)) }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    items(reading, key = { it.mangaId }) {
                        NekoFeedCover(it.coverData, it.title, "Ch. ${formatChapter(it.chapterNumber)}") {
                            navigator.push(MangaRoute(it.mangaId))
                        }
                    }
                }
            }
        }
        if (latest.isNotEmpty()) {
            item { NekoFeedHeader(stringResource(TLMR.strings.neko_feed_updates)) }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    items(latest, key = { it.mangaId }) {
                        NekoFeedCover(it.coverData, it.mangaTitle, it.chapterName) {
                            navigator.push(MangaRoute(it.mangaId))
                        }
                    }
                }
            }
        }
    }
}

private fun formatChapter(number: Double): String =
    if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()

@Composable
private fun NekoFeedHeader(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center) {
        Text(text = text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun NekoFeedCover(
    cover: tachiyomi.domain.entries.manga.model.MangaCover,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val size = (maxOf(config.screenHeightDp, config.screenWidthDp) / 6).dp
    Column(
        modifier = Modifier
            .width(size)
            .clickable(onClick = onClick),
    ) {
        coil3.compose.AsyncImage(
            model = cover,
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp),
        )
    }
}
