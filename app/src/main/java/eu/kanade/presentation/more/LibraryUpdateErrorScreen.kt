package eu.kanade.presentation.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.tachiyomi.data.library.LibraryUpdateErrorStore
import kotlinx.collections.immutable.persistentListOf
import mihon.core.navigation.AnimeRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.MigrateAnimeSearchRoute
import mihon.core.navigation.MigrateMangaSearchRoute
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen

@Composable
fun LibraryUpdateErrorScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val errors by remember { LibraryUpdateErrorStore.errorsFlow(context) }.collectAsState()

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(TLMR.strings.label_library_update_errors),
                navigateUp = navigator::pop,
                actions = {
                    if (errors.isNotEmpty()) {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(TLMR.strings.action_clear_all),
                                    icon = Icons.Outlined.DeleteSweep,
                                    onClick = { LibraryUpdateErrorStore.clear(context) },
                                ),
                            ),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        if (errors.isEmpty()) {
            EmptyScreen(
                message = stringResource(TLMR.strings.library_update_errors_empty),
                modifier = Modifier.padding(contentPadding),
            )
        } else {
            LazyColumn(contentPadding = contentPadding) {
                items(
                    items = errors,
                    key = { "${it.isManga}:${it.entryId}" },
                ) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                navigator.push(
                                    if (item.isManga) MangaRoute(item.entryId) else AnimeRoute(item.entryId),
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.sourceName} • ${item.error.ifBlank { "Update failed" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                navigator.push(
                                    if (item.isManga) {
                                        MigrateMangaSearchRoute(item.entryId)
                                    } else {
                                        MigrateAnimeSearchRoute(item.entryId)
                                    },
                                )
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = stringResource(MR.strings.migrate),
                            )
                        }
                    }
                }
            }
        }
    }
}
