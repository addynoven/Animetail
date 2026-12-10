package eu.kanade.tachiyomi.ui.browse.manga.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.manga.MangaSourceOptionsDialog
import eu.kanade.presentation.browse.manga.MangaSourceUiModel
import eu.kanade.presentation.browse.manga.MangaSourcesScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mihon.core.navigation.BrowseMangaSourceRoute
import mihon.core.navigation.GlobalMangaSearchRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaSourcesFilterRoute
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.TravelExplore
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun mangaSourcesTab(novelsOnly: Boolean = false): TabContent {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<MangaSourcesViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val filteredState = remember(state, novelsOnly) {
        val kept = mutableListOf<MangaSourceUiModel>()
        var pendingHeader: MangaSourceUiModel.Header? = null
        state.items.forEach { entry ->
            when (entry) {
                is MangaSourceUiModel.Header -> pendingHeader = entry
                is MangaSourceUiModel.Item -> {
                    if (LnReaderNovelSource.isLnReaderId(entry.source.id) == novelsOnly) {
                        pendingHeader?.let {
                            kept.add(it)
                            pendingHeader = null
                        }
                        kept.add(entry)
                    }
                }
            }
        }
        state.copy(items = kept)
    }

    return TabContent(
        titleRes = if (novelsOnly) TLMR.strings.label_novel_sources else AYMR.strings.label_manga_sources,
        actions = listOf(
            AppBar.Action(
                title = stringResource(MR.strings.action_global_search),
                icon = MaterialSymbols.Rounded.TravelExplore,
                onClick = { navigator.push(GlobalMangaSearchRoute()) },
            ),
            AppBar.Action(
                title = stringResource(MR.strings.action_filter),
                icon = MaterialSymbols.Rounded.FilterList,
                onClick = { navigator.push(MangaSourcesFilterRoute) },
            ),
        ),
        content = { contentPadding, snackbarHostState ->
            MangaSourcesScreen(
                state = filteredState,
                contentPadding = contentPadding,
                onClickItem = { source, listing ->
                    navigator.push(BrowseMangaSourceRoute(source.id, listing.query))
                },
                onClickPin = viewModel::togglePin,
                onLongClickItem = viewModel::showSourceDialog,
            )

            state.dialog?.let { dialog ->
                val source = dialog.source
                MangaSourceOptionsDialog(
                    source = source,
                    onClickPin = {
                        viewModel.togglePin(source)
                        viewModel.closeDialog()
                    },
                    onClickDisable = {
                        viewModel.toggleSource(source)
                        viewModel.closeDialog()
                    },
                    onClickToggleDataSaver = {
                        viewModel.toggleExcludeFromMangaDataSaver(source)
                        viewModel.closeDialog()
                    }.takeIf { state.dataSaverEnabled },
                    onDismiss = viewModel::closeDialog,
                )
            }

            val internalErrString = stringResource(MR.strings.internal_error)
            LaunchedEffect(Unit) {
                viewModel.events.collectLatest { event ->
                    when (event) {
                        MangaSourcesViewModel.Event.FailedFetchingSources -> {
                            launch { snackbarHostState.showSnackbar(internalErrString) }
                        }
                    }
                }
            }
        },
    )
}
