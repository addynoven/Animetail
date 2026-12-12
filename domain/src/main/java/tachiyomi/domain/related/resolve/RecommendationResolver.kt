package tachiyomi.domain.related.resolve

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.related.TitleMatcher

/** Which catalogue a recommendation is opened in. */
enum class ResolveKind { MANGA, ANIME }

/** An entry of one source: all that is needed to open it, without searching again. */
data class ResolvedTarget(
    val sourceId: Long,
    val url: String,
    val title: String,
    val thumbnailUrl: String? = null,
)

/** One search result of a source. */
data class SourceHit(val title: String, val url: String, val thumbnailUrl: String? = null)

/** A source the resolver may search. [id] is the source id. */
interface ResolveSource {
    val id: Long
    suspend fun search(query: String): List<SourceHit>
}

/** Remembers which source entry a recommendation title resolved to, so the next tap is instant and offline-safe. */
interface RecommendationResolutionStore {
    /** The cached target, or `null` when none was stored or it expired at [now]. */
    suspend fun get(kind: ResolveKind, titleKey: String, now: Long): ResolvedTarget?

    suspend fun put(kind: ResolveKind, titleKey: String, target: ResolvedTarget, expiresAt: Long)

    suspend fun delete(kind: ResolveKind, titleKey: String)
}

sealed interface Resolution {
    data class Found(val target: ResolvedTarget, val fromCache: Boolean) : Resolution

    /** Nothing confident enough to open without asking the user. */
    data object NoMatch : Resolution
}

/**
 * Turns a recommendation that has only a title (AniList, Jikan, Kitsu, MangaUpdates) into an entry of one of the
 * user's sources, so a tap opens the entry and not a list of search results.
 *
 * Sources are searched in parallel, at most [maxSources] of them (the caller passes them preferred first), each with
 * its own [perSourceTimeoutMs]. The best title match wins, scored by [TitleMatcher] (an exact normalized title first,
 * then any other name of the title, then a fuzzy match at or above [threshold]). Equally good matches go to the source
 * that comes first. When nothing reaches the threshold the answer is [Resolution.NoMatch]: a wrong entry is worse
 * than asking.
 */
class RecommendationResolver(
    private val store: RecommendationResolutionStore,
    private val maxSources: Int = DEFAULT_MAX_SOURCES,
    private val perSourceTimeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val threshold: Double = TitleMatcher.DEFAULT_THRESHOLD,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /**
     * @param titles The main title first, then other names (original title, synonyms).
     * @param sources The sources to search, preferred first.
     * @param isUsable Whether a cached target's source is still installed and enabled.
     */
    suspend fun resolve(
        kind: ResolveKind,
        titles: List<String>,
        sources: List<ResolveSource>,
        isUsable: (ResolvedTarget) -> Boolean = { true },
    ): Resolution {
        val names = titles.filter { TitleMatcher.normalize(it).isNotEmpty() }.distinctBy(TitleMatcher::normalize)
        if (names.isEmpty()) return Resolution.NoMatch
        val key = keyOf(names.first())

        val cached = store.get(kind, key, now())
        if (cached != null) {
            if (isUsable(cached)) return Resolution.Found(cached, fromCache = true)
            store.delete(kind, key)
        }

        val queries = names.take(MAX_QUERIES)
        val searched = sources.take(maxSources)
        val best = coroutineScope {
            searched.mapIndexed { order, source ->
                async { searchSource(order, source, queries, names) }
            }.awaitAll()
        }.flatten().maxWithOrNull(compareBy<Scored> { it.score }.thenByDescending { it.order })

        if (best == null || best.score < threshold) return Resolution.NoMatch
        val target = ResolvedTarget(best.sourceId, best.hit.url, best.hit.title, best.hit.thumbnailUrl)
        store.put(kind, key, target, now() + ttlMs)
        return Resolution.Found(target, fromCache = false)
    }

    private suspend fun searchSource(
        order: Int,
        source: ResolveSource,
        queries: List<String>,
        names: List<String>,
    ): List<Scored> {
        val hits = withTimeoutOrNull(perSourceTimeoutMs) {
            queries.flatMap { query ->
                // A source that fails or does not support search just has no answer.
                runCatching { source.search(query) }.getOrDefault(emptyList())
            }
        }.orEmpty()
        return hits.distinctBy { it.url }.map { Scored(order, source.id, it, TitleMatcher.score(names, listOf(it.title))) }
    }

    private class Scored(val order: Int, val sourceId: Long, val hit: SourceHit, val score: Double)

    companion object {
        const val DEFAULT_MAX_SOURCES = 12
        const val DEFAULT_TIMEOUT_MS = 8_000L
        const val DEFAULT_TTL_MS = 30L * 24 * 60 * 60 * 1000
        private const val MAX_QUERIES = 2

        fun keyOf(title: String): String = TitleMatcher.normalize(title)
    }
}
