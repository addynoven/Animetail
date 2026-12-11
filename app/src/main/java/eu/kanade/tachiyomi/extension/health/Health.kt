package eu.kanade.tachiyomi.extension.health

import kotlinx.serialization.Serializable

/** Outcome of testing one extension (or one of its sources). */
enum class Health {
    WORKING,
    BROKEN,
    NOT_LOADABLE,
    SLOW,
    CLOUDFLARE,

    /** Not tested on purpose: NSFW filtered out by the user's settings, or an extension that isn't trusted. */
    SKIPPED,
}

/** One call made against a source: popular, search, details, chapters, pages, hosters, videos... */
@Serializable
data class StageResult(
    val stage: String,
    val ok: Boolean,
    val ms: Long,
    val error: String? = null,
)

@Serializable
data class SourceResult(
    val source: String,
    val lang: String,
    val health: Health,
    val failingStage: String? = null,
    val error: String? = null,
    val stages: List<StageResult>,
)

@Serializable
data class ExtensionResult(
    val kind: String,
    val pkg: String,
    val name: String,
    val lang: String,
    val nsfw: Boolean,
    val version: String,
    val health: Health,
    val failingStage: String? = null,
    val error: String? = null,
    val totalMs: Long,
    val testedAt: String,
    val sources: List<SourceResult> = emptyList(),
)

object HealthClassifier {
    const val SLOW_MS = 20_000L

    private val cloudflare = Regex("cloudflare|cf-mitigated|just a moment|challenge|captcha", RegexOption.IGNORE_CASE)

    fun isCloudflare(error: String?): Boolean = error != null && cloudflare.containsMatchIn(error)

    /**
     * Health of a single source from the calls made against it. A failed call decides it: Cloudflare when the error
     * says so, otherwise BROKEN. When every call passed, any call slower than [SLOW_MS] makes it SLOW.
     */
    fun classifySource(stages: List<StageResult>): Health {
        val failed = stages.firstOrNull { !it.ok }
        return when {
            // The source answered the first call, so a later call timing out means slow, not dead
            failed != null && failed.error?.startsWith("timeout") == true && stages.indexOf(failed) > 0 -> Health.SLOW
            failed != null -> if (isCloudflare(failed.error)) Health.CLOUDFLARE else Health.BROKEN
            stages.any { it.ms > SLOW_MS } -> Health.SLOW
            else -> Health.WORKING
        }
    }

    /**
     * Health of an extension from its sources. A source that works is enough: WORKING beats SLOW beats the failures.
     * An extension with no testable source is BROKEN. [loadFailure] (install or load problem) wins over everything.
     */
    fun classifyExtension(loadFailure: String?, sources: List<Health>): Health {
        if (loadFailure != null) return Health.NOT_LOADABLE
        if (sources.isEmpty()) return Health.BROKEN
        val order = listOf(Health.WORKING, Health.SLOW, Health.CLOUDFLARE, Health.BROKEN, Health.NOT_LOADABLE)
        return sources.minBy { order.indexOf(it) }
    }

    /** The order the results list groups by, worst last. NOT_LOADABLE counts as broken. */
    enum class Group { WORKING, SLOW, CLOUDFLARE, BROKEN, SKIPPED }

    fun groupOf(health: Health): Group = when (health) {
        Health.WORKING -> Group.WORKING
        Health.SLOW -> Group.SLOW
        Health.CLOUDFLARE -> Group.CLOUDFLARE
        Health.BROKEN, Health.NOT_LOADABLE -> Group.BROKEN
        Health.SKIPPED -> Group.SKIPPED
    }

    private val movie = Regex("movie|film|cine|flix|streamingcommunity|series|tmdb|vidsrc", RegexOption.IGNORE_CASE)

    /** Movies are anime-extension packages; there is no flag for them, so go by the name. */
    fun isMovieExtension(pkg: String, name: String): Boolean = movie.containsMatchIn(pkg) || movie.containsMatchIn(name)
}
