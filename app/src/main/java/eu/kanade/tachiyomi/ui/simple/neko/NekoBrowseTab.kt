/*
 * Adapted from Neko (https://github.com/nekomangaorg/Neko), Apache License 2.0:
 * org.nekomanga.presentation.screens.browse.BrowseHomePage and BrowseScreen (rows of covers under a tappable
 * title, a random entry, a floating "Home page | Search" pill), and org.nekomanga.presentation.components.ButtonGroup.
 * Rewritten on this app's models: rows come from MangaDexApi, a tap opens this app's own entry for the title.
 */
package eu.kanade.tachiyomi.ui.simple.neko

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.network.httpHeaders
import dev.zacsweers.metrox.viewmodel.metroViewModel
import tachiyomi.domain.browse.BrowseRow
import tachiyomi.domain.browse.BrowseTitle
import kotlinx.coroutines.launch
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen

@Composable
fun NekoBrowseTab() {
    val viewModel = metroViewModel<NekoBrowseViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val noSource = stringResource(TLMR.strings.neko_no_mangadex)
    val openedFromOther = stringResource(TLMR.strings.neko_opened_from_other)

    val open: (BrowseTitle) -> Unit = { title ->
        scope.launch {
            val id = viewModel.localMangaId(title)
            if (id != null) {
                // Opened after the check, so Back never lands on an empty entry
                viewModel.state.value.fallbackNotice?.let {
                    Toast.makeText(context, openedFromOther.replace("%1\$s", it), Toast.LENGTH_LONG).show()
                    viewModel.dismissFallbackNotice()
                }
                navigator.push(MangaRoute(id, true))
            } else {
                Toast.makeText(context, noSource, Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        val sources by viewModel.sourcesStatus.collectAsStateWithLifecycle()
        when (state.page) {
            NekoBrowsePage.HOME -> when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(TLMR.strings.neko_browse_error))
                    Button(onClick = viewModel::retrySources, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(TLMR.strings.neko_retry))
                    }
                }
                else -> NekoBrowseHome(
                    rows = state.rows,
                    onOpen = open,
                    onRandom = {
                        scope.launch { viewModel.random()?.let(open) }
                    },
                )
            }

            NekoBrowsePage.SEARCH -> NekoBrowseSearch(
                query = state.query,
                results = state.results,
                loading = state.resultsLoading,
                error = state.searchError,
                onSearch = viewModel::search,
                onLoadMore = viewModel::loadMore,
                onOpen = open,
            )
        }

        // Friendly state while the default sources install, or why they could not
        val banner = when {
            state.searchingOtherSource -> stringResource(TLMR.strings.neko_looking_other_source)
            state.waitingForSource || sources.working -> stringResource(TLMR.strings.neko_setting_up)
            state.offline && state.page == NekoBrowsePage.HOME -> stringResource(TLMR.strings.neko_offline_cached)
            sources.error != null -> sources.error
            else -> null
        }
        if (banner != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(banner, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                if (!sources.working && !state.waitingForSource) {
                    androidx.compose.material3.TextButton(onClick = viewModel::retrySources) {
                        Text(stringResource(TLMR.strings.neko_retry))
                    }
                }
            }
        }

        NekoPill(
            items = NekoBrowsePage.entries,
            selected = state.page,
            onSelect = viewModel::setPage,
            label = {
                stringResource(
                    if (it == NekoBrowsePage.HOME) TLMR.strings.neko_home_page else TLMR.strings.neko_search,
                )
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun NekoBrowseHome(rows: List<BrowseRow>, onOpen: (BrowseTitle) -> Unit, onRandom: () -> Unit) {
    val config = LocalConfiguration.current
    val coverSize = remember(config) { (maxOf(config.screenHeightDp, config.screenWidthDp) / 5).dp }
    val header = MaterialTheme.colorScheme.primary

    LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 72.dp)) {
        items(rows, key = { it.key }) { row ->
            NekoRowHeader(row.title, header, onClick = null)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                items(row.titles, key = { it.id }) { title ->
                    NekoCoverCard(title, coverSize, onClick = { onOpen(title) })
                }
            }
        }
        item { NekoRowHeader(stringResource(TLMR.strings.neko_random), header, onClick = onRandom) }
    }
}

@Composable
private fun NekoRowHeader(text: String, color: androidx.compose.ui.graphics.Color, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, color = color, style = MaterialTheme.typography.titleLarge)
        if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Default.ArrowForward,
                modifier = Modifier.padding(start = 4.dp).size(24.dp),
                tint = color,
                contentDescription = null,
            )
        }
    }
}

@Composable
internal fun NekoCoverCard(title: BrowseTitle, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(size)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            // uploads.mangadex.org sends browser-like User-Agents (the app default) to an anti-bot challenge
            // instead of the image, so the cover request carries a plain app User-Agent
            model = coil3.request.ImageRequest.Builder(LocalContext.current)
                .data(title.coverUrl.ifBlank { null })
                .httpHeaders(
                    coil3.network.NetworkHeaders.Builder().set("User-Agent", "Animetail/1.0 (Android)").build(),
                )
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp)),
        )
        Text(
            text = title.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        if (title.subtitle.isNotBlank()) {
            Text(
                text = title.subtitle,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun NekoBrowseSearch(
    query: String,
    results: List<BrowseTitle>,
    loading: Boolean,
    error: Boolean,
    onSearch: (String) -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (BrowseTitle) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(query) }
    Column(Modifier.fillMaxSize()) {
        NekoSearchBar(
            query = text,
            onQueryChange = {
                text = it
                onSearch(it)
            },
            placeholder = stringResource(TLMR.strings.neko_browse_search),
            actions = {},
        )
        if (results.isEmpty() && !loading) {
            EmptyScreen(
                message = stringResource(
                    if (error) TLMR.strings.neko_browse_error else TLMR.strings.neko_browse_no_results,
                ),
            )
        } else {
            val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            LaunchedEffect(gridState, results.size) {
                snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                    .collect { if (it >= results.size - 4) onLoadMore() }
            }
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(120.dp),
                state = gridState,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 80.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(results, key = { it.id }) { title ->
                    NekoCoverCard(title, size = 120.dp, onClick = { onOpen(title) })
                }
            }
        }
    }
}

/** The floating pill of connected toggle buttons ("Home page | Search" here, "Summary | History | Updates" in the Feed). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> NekoPill(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        items.forEachIndexed { index, item ->
            ToggleButton(
                checked = item == selected,
                onCheckedChange = { onSelect(item) },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                Text(text = label(item), fontWeight = FontWeight.Medium)
            }
        }
    }
}
