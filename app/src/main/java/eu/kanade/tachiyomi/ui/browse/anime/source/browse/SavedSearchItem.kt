package eu.kanade.tachiyomi.ui.browse.anime.source.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.SuggestionChip
import eu.kanade.presentation.components.SuggestionChipDefaults
import kotlinx.collections.immutable.ImmutableList
import tachiyomi.domain.source.anime.model.EXHSavedSearch
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.SettingsItemsPaddings
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun SavedSearchItem(
    savedSearches: ImmutableList<EXHSavedSearch>,
    onSavedSearch: (EXHSavedSearch) -> Unit,
    onSavedSearchPress: (EXHSavedSearch) -> Unit,
    // KMK -->
    onSavedSearchPressDesc: String,
    // KMK <--
    onUpdateSearch: ((EXHSavedSearch) -> Unit)? = null,
    onAddToFeed: ((EXHSavedSearch) -> Unit)? = null,
) {
    SavedSearchChipRow(
        items = savedSearches,
        nameOf = { it.name },
        onSavedSearch = onSavedSearch,
        onSavedSearchPress = onSavedSearchPress,
        onSavedSearchPressDesc = onSavedSearchPressDesc,
        onUpdateSearch = onUpdateSearch,
        onAddToFeed = onAddToFeed,
    )
}

@Composable
fun <T> SavedSearchChipRow(
    items: ImmutableList<T>,
    nameOf: (T) -> String,
    onSavedSearch: (T) -> Unit,
    onSavedSearchPress: (T) -> Unit,
    onSavedSearchPressDesc: String,
    onUpdateSearch: ((T) -> Unit)? = null,
    onAddToFeed: ((T) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    var menuSearch by remember { mutableStateOf<T?>(null) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = SettingsItemsPaddings.Horizontal,
                vertical = SettingsItemsPaddings.Vertical,
            ),
    ) {
        Text(
            text = onSavedSearchPressDesc,
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(
            modifier = Modifier.padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { search ->
                Box {
                    SuggestionChip(
                        onClick = { onSavedSearch(search) },
                        onLongClick = {
                            if (onUpdateSearch != null || onAddToFeed != null) {
                                menuSearch = search
                            } else {
                                onSavedSearchPress(search)
                            }
                        },
                        label = {
                            Text(
                                text = nameOf(search),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                    DropdownMenu(
                        expanded = menuSearch == search,
                        onDismissRequest = { menuSearch = null },
                    ) {
                        if (onUpdateSearch != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(TLMR.strings.saved_search_update)) },
                                onClick = {
                                    menuSearch = null
                                    onUpdateSearch(search)
                                },
                            )
                        }
                        if (onAddToFeed != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(TLMR.strings.saved_search_add_to_feed)) },
                                onClick = {
                                    menuSearch = null
                                    onAddToFeed(search)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(MR.strings.action_delete)) },
                            onClick = {
                                menuSearch = null
                                onSavedSearchPress(search)
                            },
                        )
                    }
                }
            }
        }
    }
}
