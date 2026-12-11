package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import eu.kanade.tachiyomi.ui.browse.bulk.BulkFavoriteController
import eu.kanade.tachiyomi.ui.browse.bulk.BulkFavoriteState
import tachiyomi.domain.entries.BulkDuplicateChoice
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Shown while a bulk add is stopped on an entry whose name is already in the library.
 * The choices follow [BulkDuplicateChoice]; "Show entry" opens the library entry and leaves the question open.
 */
@Composable
fun BulkDuplicateDialog(
    entryTitle: String,
    duplicateTitle: String,
    onChoice: (BulkDuplicateChoice) -> Unit,
    onShowEntry: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onChoice(BulkDuplicateChoice.Cancel) },
        title = { Text(text = stringResource(TLMR.strings.bulk_duplicate_title)) },
        text = {
            Text(text = stringResource(TLMR.strings.bulk_duplicate_message, entryTitle, duplicateTitle))
        },
        confirmButton = {
            Column {
                TextButton(onClick = { onChoice(BulkDuplicateChoice.AllowIt) }) {
                    Text(text = stringResource(TLMR.strings.bulk_duplicate_allow))
                }
                TextButton(onClick = { onChoice(BulkDuplicateChoice.SkipIt) }) {
                    Text(text = stringResource(TLMR.strings.bulk_duplicate_skip))
                }
                TextButton(onClick = onShowEntry) {
                    Text(text = stringResource(TLMR.strings.bulk_duplicate_show))
                }
                TextButton(onClick = { onChoice(BulkDuplicateChoice.AllowAll) }) {
                    Text(text = stringResource(TLMR.strings.bulk_duplicate_allow_all))
                }
                TextButton(onClick = { onChoice(BulkDuplicateChoice.SkipAll) }) {
                    Text(text = stringResource(TLMR.strings.bulk_duplicate_skip_all))
                }
                TextButton(onClick = { onChoice(BulkDuplicateChoice.Cancel) }) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            }
        },
    )
}

/** Renders the bulk duplicate question for [controller] when one is pending. */
@Composable
fun <E : Any> BulkDuplicateDialogHost(
    dialog: BulkFavoriteState.Dialog<E>?,
    controller: BulkFavoriteController<E>,
    titleOf: (E) -> String,
    onShowEntry: (E) -> Unit,
) {
    val duplicate = dialog as? BulkFavoriteState.Dialog.Duplicate<E> ?: return
    BulkDuplicateDialog(
        entryTitle = titleOf(duplicate.entries[duplicate.index]),
        duplicateTitle = titleOf(duplicate.duplicate),
        onChoice = controller::onDuplicateChoice,
        onShowEntry = { onShowEntry(duplicate.duplicate) },
    )
}
