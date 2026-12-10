package eu.kanade.tachiyomi.ui.simple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.home.HomeFeedScreen
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryTab
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryTab
import eu.kanade.tachiyomi.ui.updates.RecentsTab
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.SimpleSearchRoute
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

private enum class SimpleLibraryPage { WATCH, READ, RECENT }

/**
 * Simple's Home: a search box on top, then the existing home feed. Searching opens [SimpleSearchScreen],
 * which looks in every active source of the content types the user picked.
 */
@Composable
fun SimpleHomeTab() {
    val navigator = LocalNavigator.current
    var query by rememberSaveable { mutableStateOf("") }

    // windowInsetsPadding consumes the status bar inset, so the feed below doesn't pad for it again
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text(stringResource(TLMR.strings.simple_search_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    if (query.isNotBlank()) navigator.push(SimpleSearchRoute(query.trim()))
                },
            ),
        )
        Box(modifier = Modifier.weight(1f)) {
            HomeFeedScreen(simple = true)
        }
    }
}

/**
 * Simple's single Library: Watch, Read and Recent (updates and history) behind a small switch. Only the
 * content types the user picked get a page. The existing library screens are shown as they are.
 */
@Composable
fun SimpleLibraryTab() {
    val context = LocalContext.current
    val modePreferences = remember { context.appGraph.modePreferences }
    val visibility by remember { modePreferences.visibilityFlow() }
        .collectAsState(initial = remember { modePreferences.visibility() })

    val pages = buildList {
        if (visibility.showWatchLibraryTab) add(SimpleLibraryPage.WATCH)
        if (visibility.showReadLibraryTab) add(SimpleLibraryPage.READ)
        add(SimpleLibraryPage.RECENT)
    }
    var chosen by rememberSaveable { mutableStateOf(SimpleLibraryPage.WATCH) }
    val page = if (chosen in pages) chosen else pages.first()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        if (pages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pages.forEach { option ->
                    FilterChip(
                        selected = option == page,
                        onClick = { chosen = option },
                        label = {
                            Text(
                                stringResource(
                                    when (option) {
                                        SimpleLibraryPage.WATCH -> TLMR.strings.simple_library_watch
                                        SimpleLibraryPage.READ -> TLMR.strings.simple_library_read
                                        SimpleLibraryPage.RECENT -> TLMR.strings.simple_library_recent
                                    },
                                ),
                            )
                        },
                    )
                }
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            when (page) {
                SimpleLibraryPage.WATCH -> AnimeLibraryTab()
                SimpleLibraryPage.READ -> MangaLibraryTab()
                SimpleLibraryPage.RECENT -> RecentsTab()
            }
        }
    }
}
