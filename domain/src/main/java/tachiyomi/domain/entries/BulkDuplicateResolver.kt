package tachiyomi.domain.entries

/**
 * The decisions behind bulk favoriting, shared by manga and anime and kept free of Android so they are unit
 * tested. The idea (walk the selection in order, stop at the first entry whose name is already in the library,
 * let the user pick what to do) follows Komikku's bulk favorite flow, reimplemented here.
 */
enum class BulkDuplicateChoice {
    /** Add this entry anyway and keep walking. */
    AllowIt,

    /** Drop this entry from the selection and keep walking. */
    SkipIt,

    /** Add this entry and every remaining one, duplicates included. */
    AllowAll,

    /** Add the remaining entries that are not duplicates, and drop the duplicates. */
    SkipAll,

    /** Stop and add nothing. */
    Cancel,
}

/** What the bulk add has to do after a choice: the entries to add now, or the index to look at next. */
sealed interface BulkDuplicateStep<out T> {
    /** Look for the next duplicate in [entries] starting at [startIndex]. */
    data class Continue<T>(val entries: List<T>, val startIndex: Int) : BulkDuplicateStep<T>

    /** Add exactly [entries], nothing more to ask. */
    data class Add<T>(val entries: List<T>) : BulkDuplicateStep<T>

    /** Do not add anything. */
    data object Stop : BulkDuplicateStep<Nothing>
}

object BulkDuplicateResolver {

    /**
     * Index of the first entry at or after [startIndex] that [hasDuplicate] flags, or null when none is left.
     */
    suspend fun <T> findNextDuplicate(
        entries: List<T>,
        startIndex: Int,
        hasDuplicate: suspend (T) -> Boolean,
    ): Int? {
        for (index in startIndex.coerceAtLeast(0) until entries.size) {
            if (hasDuplicate(entries[index])) return index
        }
        return null
    }

    /**
     * Applies [choice] to the duplicate found at [index] of [entries].
     *
     * Entries before [index] were already decided, so "Skip all" keeps them even when they are duplicates the
     * user allowed one by one.
     */
    suspend fun <T> resolve(
        choice: BulkDuplicateChoice,
        entries: List<T>,
        index: Int,
        hasDuplicate: suspend (T) -> Boolean,
    ): BulkDuplicateStep<T> {
        return when (choice) {
            BulkDuplicateChoice.AllowIt -> BulkDuplicateStep.Continue(entries, index + 1)

            BulkDuplicateChoice.SkipIt -> BulkDuplicateStep.Continue(
                entries.filterIndexed { i, _ -> i != index },
                index,
            )

            BulkDuplicateChoice.AllowAll -> BulkDuplicateStep.Add(entries)

            BulkDuplicateChoice.SkipAll -> BulkDuplicateStep.Add(
                entries.take(index) + entries.drop(index).filterNotSuspending { hasDuplicate(it) },
            )

            BulkDuplicateChoice.Cancel -> BulkDuplicateStep.Stop
        }
    }
}

private suspend inline fun <T> List<T>.filterNotSuspending(crossinline predicate: suspend (T) -> Boolean): List<T> {
    val result = ArrayList<T>(size)
    for (item in this) {
        if (!predicate(item)) result.add(item)
    }
    return result
}
