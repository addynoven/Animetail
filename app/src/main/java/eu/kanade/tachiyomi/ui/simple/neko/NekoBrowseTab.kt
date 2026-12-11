/*
 * Simple's Browse tab: opens the normal source browse screen (Popular, Latest and Filter chips, search, cover grid)
 * for the active default manga source, as if it had been tapped in Advanced. When that source is marked dead
 * (see DefaultSourcesManager health), the next default source in the managed order takes its place.
 * The "Home page | Search" pill adapted from Neko (Apache License 2.0,
 * org.nekomanga.presentation.components.ButtonGroup) is still used by the Feed tab.
 */
package eu.kanade.tachiyomi.ui.simple.neko

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.defaults.DefaultSourcesConfig
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import mihon.app.di.appGraph
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun NekoBrowseTab() {
    val graph = LocalContext.current.appGraph
    val defaultSources = remember { graph.defaultSourcesManager }
    val extensions = remember { graph.mangaExtensionManager }
    // Changes when the manager installs or swaps sources, so the choice below is made again
    val status by defaultSources.status.collectAsState()

    // Also changes when an extension finishes loading (the default ones install after the first frame)
    val loaded by extensions.loadedExtensionsFlow.collectAsState(initial = emptyList())
    LaunchedEffect(Unit) { defaultSources.ensureAsync() }

    val sourceId by produceState<Long?>(initialValue = null, status, loaded) {
        value = defaultSources.liveEntries(DefaultSourcesConfig.KEY_MANGA).firstNotNullOfOrNull { entry ->
            val sources = loaded.firstOrNull { it.pkgName == entry.pkg }?.sources
                ?.filterIsInstance<CatalogueSource>().orEmpty()
            (sources.firstOrNull { it.lang == "en" } ?: sources.firstOrNull())?.id
        }
    }

    val id = sourceId
    if (id != null) {
        androidx.compose.runtime.key(id) { BrowseMangaSourceScreen(id, null) }
    } else {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (status.working) {
                CircularProgressIndicator()
                Text(stringResource(TLMR.strings.neko_setting_up), modifier = Modifier.padding(top = 12.dp))
            } else {
                Text(status.error ?: stringResource(TLMR.strings.neko_browse_error), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
