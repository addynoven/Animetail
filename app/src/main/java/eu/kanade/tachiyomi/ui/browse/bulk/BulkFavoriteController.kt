package eu.kanade.tachiyomi.ui.browse.bulk

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.BulkDuplicateChoice
import tachiyomi.domain.entries.BulkDuplicateResolver
import tachiyomi.domain.entries.BulkDuplicateStep

/**
 * Selection and "add to library" for a screen that lists manga or anime, shared by browse and global search.
 * Selection keeps the entries themselves (not ids), because global search mixes entries of several sources.
 *
 * Adding walks the selection in order. When an entry has the same name as one already in the library the walk
 * stops on a [BulkFavoriteState.Dialog.Duplicate] and waits for [onDuplicateChoice].
 *
 * @param findDuplicates the library entries that share the name of the given entry.
 * @param addToLibrary the same add path as a single add, chapter or episode fetch included.
 */
class BulkFavoriteController<E : Any>(
    private val scope: CoroutineScope,
    private val idOf: (E) -> Long,
    private val isFavorite: (E) -> Boolean,
    private val findDuplicates: suspend (E) -> List<E>,
    private val addToLibrary: suspend (E) -> Unit,
) {
    private val mutableState = MutableStateFlow(BulkFavoriteState<E>())
    val state: StateFlow<BulkFavoriteState<E>> = mutableState.asStateFlow()

    private var job: Job? = null

    fun toggleSelection(entry: E) {
        mutableState.update { current ->
            val id = idOf(entry)
            val next = if (current.selection.any { idOf(it) == id }) {
                current.selection.filterNot { idOf(it) == id }
            } else {
                current.selection + entry
            }
            current.copy(selection = next.toImmutableList(), active = true)
        }
    }

    fun selectAll(entries: List<E>) {
        mutableState.update { current ->
            val known = current.selection.mapTo(HashSet()) { idOf(it) }
            current.copy(selection = (current.selection + entries.filter { known.add(idOf(it)) }).toImmutableList())
        }
    }

    fun reverseSelection(entries: List<E>) {
        mutableState.update { current ->
            val selected = current.selection.mapTo(HashSet()) { idOf(it) }
            current.copy(selection = entries.filter { idOf(it) !in selected }.toImmutableList())
        }
    }

    /** Turns selection mode on or off; turning it off clears the selection. */
    fun setSelectionMode(on: Boolean) {
        if (on) mutableState.update { it.copy(active = true) } else clearSelection()
    }

    fun clearSelection() {
        if (mutableState.value.isRunning) return
        job?.cancel()
        mutableState.value = BulkFavoriteState()
    }

    fun isSelected(entry: E): Boolean = mutableState.value.selection.any { idOf(it) == idOf(entry) }

    /** Starts adding the whole selection (entries already in the library are ignored). */
    fun addSelectionToLibrary() {
        val targets = mutableState.value.selection.filterNot(isFavorite)
        if (targets.isEmpty() || mutableState.value.isRunning) return
        mutableState.update { it.copy(isRunning = true) }
        walk(targets, 0)
    }

    @Suppress("UNCHECKED_CAST")
    fun onDuplicateChoice(choice: BulkDuplicateChoice) {
        val dialog = mutableState.value.dialog as? BulkFavoriteState.Dialog.Duplicate<E> ?: return // unchecked: only this controller sets it
        mutableState.update { it.copy(dialog = null) }
        job = scope.launch {
            try {
                when (
                    val step = BulkDuplicateResolver.resolve(
                        choice,
                        dialog.entries,
                        dialog.index,
                    ) { hasDuplicate(it) }
                ) {
                    is BulkDuplicateStep.Continue -> findNextAndAdd(step.entries, step.startIndex)
                    is BulkDuplicateStep.Add -> addAll(step.entries)
                    BulkDuplicateStep.Stop -> mutableState.update { it.copy(isRunning = false) }
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Bulk favorite failed" }
                mutableState.update { it.copy(isRunning = false) }
            }
        }
    }

    private suspend fun hasDuplicate(entry: E): Boolean = findDuplicates(entry).isNotEmpty()

    private fun walk(entries: List<E>, startIndex: Int) {
        job = scope.launch {
            try {
                findNextAndAdd(entries, startIndex)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Bulk favorite failed" }
                mutableState.update { it.copy(isRunning = false) }
            }
        }
    }

    private suspend fun findNextAndAdd(entries: List<E>, startIndex: Int) {
        val index = withIOContext {
            BulkDuplicateResolver.findNextDuplicate(entries, startIndex) { hasDuplicate(it) }
        }
        if (index == null) {
            addAll(entries)
            return
        }
        val duplicates = withIOContext { findDuplicates(entries[index]) }
        mutableState.update {
            it.copy(
                dialog = BulkFavoriteState.Dialog.Duplicate(
                    entries = entries,
                    index = index,
                    duplicate = duplicates.first(),
                ),
            )
        }
    }

    private suspend fun addAll(entries: List<E>) {
        withIOContext {
            entries.forEach { entry ->
                try {
                    addToLibrary(entry)
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    logcat(LogPriority.ERROR, e) { "Could not add an entry to the library" }
                }
            }
        }
        mutableState.value = BulkFavoriteState()
    }
}

@Immutable
data class BulkFavoriteState<E : Any>(
    val selection: ImmutableList<E> = persistentListOf(),
    val active: Boolean = false,
    val isRunning: Boolean = false,
    val dialog: Dialog<E>? = null,
) {
    val selectionMode: Boolean get() = active || selection.isNotEmpty() || isRunning

    sealed interface Dialog<out E> {
        /** [entries][index] has the same name as [duplicate], which is already in the library. */
        data class Duplicate<E>(val entries: List<E>, val index: Int, val duplicate: E) : Dialog<E>
    }
}
