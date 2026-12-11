package eu.kanade.tachiyomi.extension.health

import mihon.domain.extension.model.ContentWarning

/** The kinds of extension the health test knows. Movies are anime packages told apart by name, see [HealthClassifier]. */
object HealthKind {
    const val MANGA = "manga"
    const val ANIME = "anime"
    const val MOVIES = "movies"
    const val NOVELS = "novels"

    val ALL = setOf(MANGA, ANIME, MOVIES, NOVELS)

    /** What the user picks in the app: movies belong to anime. */
    fun category(kind: String): String = if (kind == MOVIES) ANIME else kind

    /** The kinds a user-facing category stands for. */
    fun kindsOf(category: String): Set<String> = if (category == ANIME) setOf(ANIME, MOVIES) else setOf(category)
}

/** One installed extension (or novel plugin) the test can run against. */
data class HealthTarget(
    val kind: String,
    val pkg: String,
    val name: String,
    val lang: String,
    val warning: ContentWarning?,
    val version: String,
    /** False only for the debug harness, which records installs that failed. */
    val installed: Boolean = true,
    val installError: String? = null,
) {
    val nsfw: Boolean get() = warning == ContentWarning.NSFW
}

/** What the run is asked to do. */
data class RunConfig(
    val kinds: Set<String> = HealthKind.ALL,
    /** Package names (novel plugin ids) to handle; empty means no filter. */
    val only: Set<String> = emptySet(),
    /** Test again even when a result for the same version is saved. */
    val retest: Boolean = false,
    /** Extensions tested at the same time. */
    val concurrency: Int = 4,
    /** Pause while the device isn't on Wi-Fi. */
    val wifiOnly: Boolean = true,
    /** Per kind, the first N targets; 0 means all. For the debug harness. */
    val limit: Int = 0,
    /** Test exactly these instead of discovering what is installed. For the debug harness. */
    val targets: List<HealthTarget>? = null,
    /** Debug harness: test NSFW extensions whatever the user's content-warning setting says. */
    val ignoreContentWarnings: Boolean = false,
)

/** Which targets a run covers and which of those still need a test. Pure, so it can be unit tested. */
object HealthPlanner {
    fun select(all: List<HealthTarget>, config: RunConfig): List<HealthTarget> {
        val chosen = all
            .filter { it.kind in config.kinds && (config.only.isEmpty() || it.pkg in config.only) }
            .distinctBy { it.kind to it.pkg }
            .sortedBy { it.name.lowercase() }
        if (config.limit <= 0) return chosen
        return chosen.groupBy { it.kind }.values.flatMap { it.take(config.limit) }
    }

    /** Without [RunConfig.retest], a target with a saved result for the same version is done. */
    fun pending(chosen: List<HealthTarget>, saved: List<ExtensionResult>, retest: Boolean): List<HealthTarget> {
        if (retest) return chosen
        val done = saved.mapTo(HashSet()) { Triple(it.kind, it.pkg, it.version) }
        return chosen.filter { Triple(it.kind, it.pkg, it.version) !in done }
    }

    /** Why this target is not tested at all, or null when it is. */
    fun skipReason(warning: ContentWarning?, enabled: Set<ContentWarning>, ignoreFilter: Boolean = false): String? {
        if (ignoreFilter || warning == null || warning in enabled) return null
        return "Skipped: ${warning.name} extensions are hidden by your content settings"
    }
}
