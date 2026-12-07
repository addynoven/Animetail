package eu.kanade.tachiyomi.ui.updates

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.tachiyomi.ui.browse.feed.FeedScreenModel
import eu.kanade.tachiyomi.ui.history.anime.AnimeHistoryViewModel
import eu.kanade.tachiyomi.ui.history.anime.animeHistoryTab
import eu.kanade.tachiyomi.ui.history.manga.MangaHistoryViewModel
import eu.kanade.tachiyomi.ui.history.manga.mangaHistoryTab
import eu.kanade.tachiyomi.ui.home.TopLevelRoute
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.updates.anime.animeUpdatesTab
import eu.kanade.tachiyomi.ui.updates.manga.mangaUpdatesTab
import kotlinx.collections.immutable.persistentListOf
import mihon.core.navigation.DownloadQueueRoute
import mihon.core.navigation.LocalNavigator
import tachiyomi.i18n.tail.TLMR

/**
 * Combined Recents screen (power-user toggle) merging Anime/Manga Updates and History into one tab.
 */
@Composable
fun RecentsTab() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val feedScreenModel = metroViewModel<FeedScreenModel>()
    val mangaHistoryViewModel = metroViewModel<MangaHistoryViewModel>()
    val mangaHistoryState by mangaHistoryViewModel.state.collectAsStateWithLifecycle()
    val animeHistoryViewModel = metroViewModel<AnimeHistoryViewModel>()
    val animeHistoryState by animeHistoryViewModel.state.collectAsStateWithLifecycle()

    TabbedScreen(
        titleRes = TLMR.strings.label_recents,
        tabs = persistentListOf(
            animeUpdatesTab(context, fromMore = false),
            mangaUpdatesTab(context, fromMore = false),
            animeHistoryTab(context, fromMore = false),
            mangaHistoryTab(context, fromMore = false),
        ),
        mangaSearchQuery = mangaHistoryState.searchQuery,
        onChangeMangaSearchQuery = mangaHistoryViewModel::updateSearchQuery,
        animeSearchQuery = animeHistoryState.searchQuery,
        onChangeAnimeSearchQuery = animeHistoryViewModel::search,
        feedScreenModel = feedScreenModel,
    )

    ResultEffect<Unit>(resultKey = TopLevelRoute.Updates.reselectEventKey) {
        navigator.push(DownloadQueueRoute)
    }

    LaunchedEffect(Unit) {
        (context as? MainActivity)?.ready = true
    }
}
