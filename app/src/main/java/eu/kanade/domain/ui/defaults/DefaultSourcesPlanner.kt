package eu.kanade.domain.ui.defaults

/** What to keep and what to install for one content type. */
data class SourcePlan(
    val active: List<ManagedEntry>,
    val toInstall: List<ManagedEntry>,
    /** True when every entry is dead or blocked, so Simple has to tell the user plainly. */
    val exhausted: Boolean,
)

object DefaultSourcesPlanner {
    /**
     * Takes the first [activeCount] entries that are not dead, in config order. Dead entries are skipped,
     * so the next fallback moves up. Anything already installed (also by hand) counts as active.
     */
    fun plan(
        entries: List<ManagedEntry>,
        activeCount: Int,
        dead: Set<String>,
        isInstalled: (ManagedEntry) -> Boolean,
    ): SourcePlan {
        val wanted = entries.filter { it.id !in dead }.take(activeCount.coerceAtLeast(1))
        val (active, missing) = wanted.partition(isInstalled)
        return SourcePlan(active, missing, exhausted = entries.isNotEmpty() && wanted.isEmpty())
    }
}

/**
 * Counts consecutive failures per entry id. [threshold] in a row marks it dead; one success clears it.
 * Pure on purpose: the caller persists [snapshot].
 */
class SourceHealth(
    private val threshold: Int = 3,
    initial: Map<String, Int> = emptyMap(),
) {
    private val failures = initial.toMutableMap()

    fun success(id: String) {
        failures.remove(id)
    }

    fun failure(id: String) {
        failures[id] = (failures[id] ?: 0) + 1
    }

    fun isDead(id: String): Boolean = (failures[id] ?: 0) >= threshold

    fun dead(): Set<String> = failures.filterValues { it >= threshold }.keys

    fun reset() {
        failures.clear()
    }

    fun snapshot(): Map<String, Int> = failures.toMap()
}
