package tachiyomi.domain.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Simple mode's Browse: the source you browse is the source you read. [sources] is the ordered list (MangaFire,
 * Mangakakalot, MangaDex); the first one that answers is the active source and all rows and results come from
 * it. When it errors or returns nothing, Browse switches as a whole to the next one and remembers the failure
 * for [failureMillis]. Each row is cached per source: popular and latest for 6 hours, seasonal for 7 days.
 */
class SourceBrowse(
    private val sources: suspend () -> List<BrowseSource>,
    private val cache: BrowseCache,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeoutMillis: Long = TIMEOUT_MILLIS,
    private val failureMillis: Long = FAILURE_MILLIS,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val failedAt = mutableMapOf<String, Long>()

    data class Home(val sourceId: String, val rows: List<BrowseRow>)
    data class Results(val sourceId: String, val page: BrowsePage)

    /** Forget which sources failed, so the next load tries them all from the top again. */
    fun retry() = failedAt.clear()

    suspend fun home(): Home = firstWorking(null) { source -> Home(source.id, rows(source)) }

    /** [only] pins the search to one source (the next pages of a search keep the source of the first page). */
    suspend fun search(query: String, page: Int, only: String? = null): Results =
        firstWorking(only) { source ->
            val result = withTimeout(timeoutMillis) { source.search(query, page) }
            if (page == 1 && result.titles.isEmpty() && query.isBlank()) error("${source.id} listed nothing")
            Results(source.id, result)
        }

    private suspend fun <T> firstWorking(only: String?, block: suspend (BrowseSource) -> T): T {
        val now = clock()
        val all = sources().filter { only == null || it.id == only }
        // Sources that failed recently go last instead of being dropped, so one still answers when all failed
        val (recent, ok) = all.partition { s -> failedAt[s.id]?.let { now - it < failureMillis } == true }
        for (source in ok + recent) {
            try {
                val value = block(source)
                failedAt.remove(source.id)
                logcat(LogPriority.INFO, tag = TAG) { "answered by ${source.id}" }
                return value
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                failedAt[source.id] = clock()
                logcat(LogPriority.WARN, tag = TAG) { "${source.id} failed: $e" }
            }
        }
        throw BrowseUnavailableException()
    }

    private suspend fun rows(source: BrowseSource): List<BrowseRow> = coroutineScope {
        val latest = async { runCatching { cached(source, "latest", HOME_TTL_MILLIS) { source.latest() } }.getOrNull() }
        val seasonal = async { runCatching { cached(source, "seasonal", SEASONAL_TTL_MILLIS) { source.seasonal() } }.getOrNull() }
        // Popular decides whether the source works: it throws (or is empty) and Browse moves on
        val popular = cached(source, "popular", HOME_TTL_MILLIS) { source.popular(1) }
        check(!popular.titles.isEmpty()) { "${source.id} listed nothing" }
        listOfNotNull(
            BrowseRow("popular", "Popular", popular.titles),
            latest.await()?.takeIf { it.titles.isNotEmpty() }?.let { BrowseRow("latest", "Latest updates", it.titles) },
            seasonal.await()?.takeIf { it.titles.isNotEmpty() }?.let { BrowseRow("seasonal", "Seasonal", it.titles) },
        )
    }

    private suspend fun cached(source: BrowseSource, row: String, ttl: Long, fetch: suspend () -> BrowsePage?): BrowsePage {
        val key = "${source.id}:$row"
        cache.get(key)?.takeIf { clock() - it.storedAt < ttl }?.let { entry ->
            runCatching { json.decodeFromString(BrowsePage.serializer(), entry.json) }.getOrNull()?.let { return it }
        }
        val page = withTimeout(timeoutMillis) { fetch() } ?: error("${source.id} has no $row list")
        if (page.titles.isNotEmpty()) cache.put(key, json.encodeToString(BrowsePage.serializer(), page), clock())
        return page
    }

    companion object {
        const val TAG = "SourceBrowse"
        val TIMEOUT_MILLIS = 20.seconds.inWholeMilliseconds
        val FAILURE_MILLIS = 10.minutes.inWholeMilliseconds
        val HOME_TTL_MILLIS = 6.hours.inWholeMilliseconds
        val SEASONAL_TTL_MILLIS = 7.days.inWholeMilliseconds
    }
}
