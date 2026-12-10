package tachiyomi.domain.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.related.service.ProviderCircuitBreaker
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Asks the discovery providers in order (MangaDex, then AniList) and keeps what answers.
 *
 * Every successful answer is saved in [cache]. A saved answer inside its time to live is returned without any
 * request; an older one is returned first and then refreshed (stale while revalidate); when every provider fails
 * the saved answer is returned again, marked offline. Only when nothing is saved is
 * [BrowseUnavailableException] thrown. A provider that throws or times out counts as failed in the shared
 * [breaker], which skips one that failed three times in a row for 10 minutes.
 */
class BrowseChain(
    private val providers: List<BrowseProvider>,
    private val cache: BrowseCache,
    private val breaker: ProviderCircuitBreaker? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeoutMillis: Long = TIMEOUT_MILLIS,
    private val homeTtlMillis: Long = HOME_TTL_MILLIS,
    private val searchTtlMillis: Long = SEARCH_TTL_MILLIS,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun home(): Flow<BrowseResult<List<BrowseRow>>> =
        load("home", homeTtlMillis, ListSerializer(BrowseRow.serializer()), { it.isEmpty() }) { it.homeRows() }

    fun search(query: String, page: Int): Flow<BrowseResult<BrowsePage>> =
        load("search:${query.trim().lowercase()}:$page", searchTtlMillis, BrowsePage.serializer(), { it.titles.isEmpty() }) {
            it.search(query, page)
        }

    private fun <T> load(
        key: String,
        ttl: Long,
        serializer: KSerializer<T>,
        isEmpty: (T) -> Boolean,
        call: suspend (BrowseProvider) -> T,
    ): Flow<BrowseResult<T>> = flow {
        val saved = cache.get(key)?.let { entry ->
            runCatching { json.decodeFromString(serializer, entry.json) }.getOrNull()?.let { it to entry.storedAt }
        }
        val fresh = saved != null && clock() - saved.second < ttl
        if (saved != null) emit(BrowseResult(saved.first, CACHE, stale = !fresh))
        if (fresh) return@flow

        val live = ask(call, isEmpty)
        when {
            live != null -> {
                cache.put(key, json.encodeToString(serializer, live.first), clock())
                emit(BrowseResult(live.first, live.second))
            }
            saved != null -> emit(BrowseResult(saved.first, CACHE, stale = true, offline = true))
            else -> throw BrowseUnavailableException()
        }
    }

    /** The first non-empty answer and who gave it; an empty answer is "nothing here", the next one is asked. */
    private suspend fun <T> ask(call: suspend (BrowseProvider) -> T, isEmpty: (T) -> Boolean): Pair<T, String>? {
        var empty: Pair<T, String>? = null
        for (provider in providers) {
            if (breaker?.isOpen(provider.id) == true) {
                logcat(LogPriority.INFO, tag = TAG) { "${provider.id} skipped, its circuit is open" }
                continue
            }
            try {
                val value = withTimeout(timeoutMillis) { call(provider) }
                breaker?.recordSuccess(provider.id)
                if (isEmpty(value)) {
                    logcat(LogPriority.INFO, tag = TAG) { "${provider.id} answered with nothing" }
                    empty = empty ?: (value to provider.id)
                    continue
                }
                logcat(LogPriority.INFO, tag = TAG) { "answered by ${provider.id}" }
                return value to provider.id
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                breaker?.recordFailure(provider.id)
                logcat(LogPriority.WARN, tag = TAG) { "${provider.id} failed: $e" }
            }
        }
        return empty
    }

    companion object {
        const val TAG = "BrowseChain"
        const val CACHE = "cache"
        val TIMEOUT_MILLIS = 20.seconds.inWholeMilliseconds
        val HOME_TTL_MILLIS = 6.hours.inWholeMilliseconds
        val SEARCH_TTL_MILLIS = 15.minutes.inWholeMilliseconds
    }
}
