package eu.kanade.tachiyomi.ui.browse.smartsearch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.anime.AnimeSourcesScreen
import eu.kanade.presentation.browse.manga.MangaSourcesScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.ui.browse.anime.source.AnimeSourcesViewModel
import eu.kanade.tachiyomi.ui.browse.manga.source.MangaSourcesViewModel
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.app.di.appGraph
import mihon.core.navigation.AnimeRoute
import mihon.core.navigation.BrowseAnimeSourceRoute
import mihon.core.navigation.BrowseMangaSourceRoute
import mihon.core.navigation.GlobalAnimeSearchRoute
import mihon.core.navigation.GlobalMangaSearchRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.SmartSearchRoute
import mihon.feature.migration.list.search.SmartAnimeSourceSearchEngine
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.TravelExplore
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/*
 * Recommendations that come from a tracker have only a title. As in Komikku (exh/recs/RecommendsScreen.kt,
 * exh/ui/smartsearch (SmartSearchScreen), SourcesTab.kt; Apache License 2.0), a tap lists the sources to pick one, then looks the
 * title up in that single source and opens the best match.
 */

/** "Find in another source": the source list, a tap searches the title in that source. */
@Composable
fun FindInSourceScreen(title: String, anime: Boolean) {
    val navigator = LocalNavigator.current
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(TLMR.strings.find_in_another_source),
                subtitle = title,
                navigateUp = navigator::pop,
                actions = {
                    IconButton(
                        onClick = {
                            navigator.push(if (anime) GlobalAnimeSearchRoute(title) else GlobalMangaSearchRoute(title))
                        },
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.TravelExplore,
                            contentDescription = stringResource(MR.strings.action_global_search),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        if (anime) {
            val viewModel = metroViewModel<AnimeSourcesViewModel>()
            val state by viewModel.state.collectAsStateWithLifecycle()
            AnimeSourcesScreen(
                state = state,
                contentPadding = contentPadding,
                onClickItem = { source, _ -> navigator.push(SmartSearchRoute(source.id, title, anime = true)) },
                onClickPin = viewModel::togglePin,
                onLongClickItem = {},
            )
        } else {
            val viewModel = metroViewModel<MangaSourcesViewModel>()
            val state by viewModel.state.collectAsStateWithLifecycle()
            MangaSourcesScreen(
                state = state,
                contentPadding = contentPadding,
                onClickItem = { source, _ -> navigator.push(SmartSearchRoute(source.id, title, anime = false)) },
                onClickPin = viewModel::togglePin,
                onLongClickItem = {},
            )
        }
    }
}

private sealed interface SmartSearchResult {
    data class Found(val route: NavKey) : SmartSearchResult
    data object NotFound : SmartSearchResult
    data object Error : SmartSearchResult
}

/**
 * Searches [title] in one source with the smart search the migration uses (the cleaned title, then its longest
 * words, best similarity wins) and opens the match. With none, says so and opens that source's browse screen
 * with the title, so the user can look for it by hand.
 */
@Composable
fun SmartSearchScreen(sourceId: Long, title: String, anime: Boolean) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var result by remember(sourceId, title, anime) { mutableStateOf<SmartSearchResult?>(null) }

    var sourceName by remember(sourceId, anime) { mutableStateOf("") }

    LaunchedEffect(sourceId, title, anime) {
        sourceName = if (anime) {
            context.appGraph.animeSourceManager.get(sourceId)?.name
        } else {
            context.appGraph.mangaSourceManager.get(sourceId)?.name
        }.orEmpty()
        result = try {
            withContext(Dispatchers.IO) { search(context.appGraph, sourceId, title, anime) }
        } catch (e: CancellationException) {
            throw e
            // Throwable, not Exception: an Error from an extension's search must not crash the app.
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "Smart search failed in source $sourceId" }
            SmartSearchResult.Error
        }
    }

    LaunchedEffect(result) {
        when (val found = result) {
            null -> Unit
            is SmartSearchResult.Found -> navigator.replace(found.route)
            else -> {
                context.toast(
                    if (found is SmartSearchResult.NotFound) {
                        TLMR.strings.could_not_find_entry
                    } else {
                        TLMR.strings.automatic_search_error
                    },
                )
                navigator.replace(
                    if (anime) BrowseAnimeSourceRoute(sourceId, title) else BrowseMangaSourceRoute(sourceId, title),
                )
            }
        }
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(title = sourceName, navigateUp = navigator::pop, scrollBehavior = scrollBehavior)
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = stringResource(TLMR.strings.searching_source),
                style = MaterialTheme.typography.titleLarge,
            )
            CircularProgressIndicator(modifier = Modifier.size(56.dp))
        }
    }
}

private suspend fun search(
    graph: AppGraph,
    sourceId: Long,
    title: String,
    anime: Boolean,
): SmartSearchResult {
    if (anime) {
        val source = graph.animeSourceManager.get(sourceId) as? AnimeCatalogueSource ?: return SmartSearchResult.Error
        val match = SmartAnimeSourceSearchEngine(null).deepSearch(source, title) ?: return SmartSearchResult.NotFound
        val local = graph.networkToLocalAnime.await(match)
        return SmartSearchResult.Found(AnimeRoute(local.id, fromSource = !local.favorite))
    }
    val source = graph.mangaSourceManager.get(sourceId) as? CatalogueSource ?: return SmartSearchResult.Error
    val match = SmartSourceSearchEngine(null).deepSearch(source, title) ?: return SmartSearchResult.NotFound
    val local = graph.networkToLocalManga.await(match)
    return SmartSearchResult.Found(MangaRoute(local.id, fromSource = !local.favorite))
}
