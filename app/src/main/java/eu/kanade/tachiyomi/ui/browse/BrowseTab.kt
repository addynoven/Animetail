package eu.kanade.tachiyomi.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.core.preference.asState
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.tachiyomi.data.connections.discord.DiscordRPCService
import eu.kanade.tachiyomi.data.connections.discord.DiscordScreen
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.animeExtensionsTab
import eu.kanade.tachiyomi.ui.browse.anime.migration.sources.migrateAnimeSourceTab
import eu.kanade.tachiyomi.ui.browse.anime.source.animeSourcesTab
import eu.kanade.tachiyomi.ui.browse.feed.FeedScreenModel
import eu.kanade.tachiyomi.ui.browse.feed.feedTab
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.manga.extension.mangaExtensionsTab
import eu.kanade.tachiyomi.ui.browse.manga.migration.sources.migrateMangaSourceTab
import eu.kanade.tachiyomi.ui.browse.manga.source.mangaSourcesTab
import eu.kanade.tachiyomi.ui.browse.novel.novelPluginsTab
import eu.kanade.tachiyomi.ui.home.TopLevelRoute
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.core.navigation.GlobalAnimeSearchRoute
import mihon.core.navigation.LocalNavigator
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

data class BrowseShowExtensionsEvent(val isAnime: Boolean)

/** What kind of content the Sources / Extensions / Migrate tabs of Browse are showing. */
enum class BrowseMedia(val label: @Composable () -> String) {
    Watch({ stringResource(AYMR.strings.label_anime) }),
    Read({ stringResource(AYMR.strings.label_manga) }),
    Novels({ stringResource(TLMR.strings.label_novels) }),
}

/**
 * Wraps the per-media tabs into one Mihon-style tab: a chip row picks the media, the rest is the
 * existing tab untouched (its actions, search and badge follow the selection).
 */
@Composable
private fun mediaTab(
    titleRes: StringResource,
    media: BrowseMedia,
    onMedia: (BrowseMedia) -> Unit,
    byMedia: Map<BrowseMedia, TabContent>,
): TabContent {
    val shown = if (media in byMedia) media else byMedia.keys.first()
    val selected = byMedia.getValue(shown)
    return selected.copy(
        titleRes = titleRes,
        badgeNumber = byMedia.values.sumOf { it.badgeNumber ?: 0 }.takeIf { it > 0 },
        content = { contentPadding, snackbarHostState ->
            Column(modifier = Modifier.fillMaxSize()) {
                // A single remaining content type needs no switch
                if (byMedia.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        byMedia.keys.forEach { option ->
                            FilterChip(
                                selected = option == shown,
                                onClick = { onMedia(option) },
                                label = { Text(option.label()) },
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    selected.content(contentPadding, snackbarHostState)
                }
            }
        },
    )
}

@Composable
fun BrowseTab() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // SY -->
    val uiPreferences = remember { context.appGraph.uiPreferences }
    val hideFeedTab by remember { uiPreferences.hideFeedTab.asState(scope) }
    val feedTabInFront by remember { uiPreferences.feedTabInFront.asState(scope) }
    // SY <--

    // Hoisted for extensions tab's search bar
    val mangaExtensionsViewModel = metroViewModel<MangaExtensionsViewModel>()
    val mangaExtensionsSearchQuery by mangaExtensionsViewModel.searchQuery.collectAsStateWithLifecycle()

    val animeExtensionsViewModel = metroViewModel<AnimeExtensionsViewModel>()
    val animeExtensionsSearchQuery by animeExtensionsViewModel.searchQuery.collectAsStateWithLifecycle()

    val animeExtensionsTabContent = animeExtensionsTab(animeExtensionsViewModel)
    val mangaExtensionsTabContent = mangaExtensionsTab(mangaExtensionsViewModel)

    // KMK -->
    val feedScreenModel = metroViewModel<FeedScreenModel>()
    // KMK <--

    // One scheme for every catalogue: Sources | Extensions | Migrate, with a Watch / Read / Novels switch.
    var chosenMedia by rememberSaveable { mutableStateOf(BrowseMedia.Watch) }
    val onMedia: (BrowseMedia) -> Unit = { chosenMedia = it }

    // Content types the user hid drop out of the switch (visibility only, nothing is removed)
    val modePreferences = remember { context.appGraph.modePreferences }
    val visibility by remember { modePreferences.visibilityFlow() }
        .collectAsState(initial = remember { modePreferences.visibility() })
    val allowedMedia = BrowseMedia.entries
        .filter {
            when (it) {
                BrowseMedia.Watch -> visibility.browseWatch
                BrowseMedia.Read -> visibility.browseRead
                BrowseMedia.Novels -> visibility.browseNovels
            }
        }
        // Only Live TV left on: nothing to filter, keep the full switch
        .ifEmpty { BrowseMedia.entries }
    fun <V> Map<BrowseMedia, V>.onlyAllowed(): Map<BrowseMedia, V> = filterKeys { it in allowedMedia }.ifEmpty { this }
    val media = if (chosenMedia in allowedMedia) chosenMedia else allowedMedia.first()

    val animeSources = animeSourcesTab()
    val mangaSources = mangaSourcesTab(novelsOnly = false)
    val novelSources = mangaSourcesTab(novelsOnly = true)
    val novelPlugins = novelPluginsTab()
    val animeMigrate = migrateAnimeSourceTab()
    val mangaMigrate = migrateMangaSourceTab()

    val sourcesTab = mediaTab(
        titleRes = MR.strings.label_sources,
        media = media,
        onMedia = onMedia,
        byMedia = mapOf(
            BrowseMedia.Watch to animeSources,
            BrowseMedia.Read to mangaSources,
            BrowseMedia.Novels to novelSources,
        ).onlyAllowed(),
    )
    val extensionsTab = mediaTab(
        titleRes = MR.strings.label_extensions,
        media = media,
        onMedia = onMedia,
        byMedia = mapOf(
            BrowseMedia.Watch to animeExtensionsTabContent,
            BrowseMedia.Read to mangaExtensionsTabContent,
            BrowseMedia.Novels to novelPlugins,
        ).onlyAllowed(),
    )
    val migrateTab = mediaTab(
        titleRes = MR.strings.label_migration,
        media = media,
        onMedia = onMedia,
        // Novels live in the manga database, so they are migrated from the Read list.
        byMedia = mapOf(
            BrowseMedia.Watch to animeMigrate,
            BrowseMedia.Read to mangaMigrate,
        ).onlyAllowed(),
    )
    val feed = feedTab(
        // KMK -->
        feedScreenModel,
        // KMK <--
    )

    val tabs = when {
        hideFeedTab -> listOf(sourcesTab, extensionsTab, migrateTab)
        feedTabInFront -> listOf(feed, sourcesTab, extensionsTab, migrateTab)
        else -> listOf(sourcesTab, feed, extensionsTab, migrateTab)
    }

    val extensionsTabIndex = tabs.indexOf(extensionsTab)
    val animeExtensionsTabIndex = if (media == BrowseMedia.Watch) extensionsTabIndex else -1
    val mangaExtensionsTabIndex = if (media == BrowseMedia.Read) extensionsTabIndex else -1

    val state = rememberPagerState { tabs.size }

    TabbedScreen(
        titleRes = MR.strings.browse,
        tabs = tabs,
        state = state,
        mangaSearchQuery = mangaExtensionsSearchQuery,
        onChangeMangaSearchQuery = mangaExtensionsViewModel::search,
        animeSearchQuery = animeExtensionsSearchQuery,
        onChangeAnimeSearchQuery = animeExtensionsViewModel::search,
        animeExtensionsTabIndex = animeExtensionsTabIndex,
        mangaExtensionsTabIndex = mangaExtensionsTabIndex,
        // KMK -->
        feedScreenModel = feedScreenModel,
        // KMK <--
        scrollable = false,
    )

    ResultEffect<BrowseShowExtensionsEvent> { event ->
        chosenMedia = if (event.isAnime) BrowseMedia.Watch else BrowseMedia.Read
        if (extensionsTabIndex >= 0) {
            scope.launch { state.scrollToPage(extensionsTabIndex) }
        }
    }

    ResultEffect<Unit>(resultKey = TopLevelRoute.Browse.reselectEventKey) {
        navigator.push(GlobalAnimeSearchRoute())
    }

    LaunchedEffect(Unit) {
        (context as? MainActivity)?.ready = true
        // AM (DISCORD) -->
        DiscordRPCService.setScreen(context, DiscordScreen.BROWSE)
        // <-- AM (DISCORD)
    }
}
