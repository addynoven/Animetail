package tachiyomi.domain.related.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/**
 * Asks the providers one by one and keeps the first answer for each section: the order
 * (chain and side stories), the adaptations and the recommendations. Stops once the order and the
 * recommendations, whichever were asked for, are filled. A provider that answers with nothing is not a
 * failure, the next one is only asked for what is still empty.
 *
 * A provider that throws or takes longer than [providerTimeoutMillis] counts as failed, and the [breaker] skips
 * one that failed several times in a row for a while.
 *
 * The extension's own relations are tier 1 and the keyword search is the last tier; both are run by
 * [RelatedTitlesOrchestrator], which only calls this chain for what the extension could not give.
 */
class RelatedProviderChain(
    private val providers: List<RelatedProvider>,
    private val idStore: RelatedIdStore,
    private val breaker: ProviderCircuitBreaker? = null,
    private val providerTimeoutMillis: Long = PROVIDER_TIMEOUT_MILLIS,
) {

    /**
     * @return `null` when every provider failed, so the caller does not cache a result that
     * is only "we could not reach anyone". An empty [RelatedTitles] is a real "nothing found".
     */
    suspend fun fetch(query: RelatedQuery, now: Long, want: RelatedWant = RelatedWant.ALL): RelatedTitles? {
        var order: RelatedTitles? = null
        var recommendations: RelatedTitles? = null
        var anySucceeded = providers.isEmpty()
        var adaptations: List<RelatedMedia> = emptyList()
        var finished: Boolean? = null

        for (provider in providers) {
            if ((order != null || !want.order) && (recommendations != null || !want.recommendations)) break
            if (breaker?.isOpen(provider.id) == true) {
                logcat(LogPriority.INFO) { "Related provider ${provider.id} skipped, its circuit is open" }
                continue
            }
            try {
                val titles = withTimeout(providerTimeoutMillis) {
                    val externalId = externalIdFor(provider, query, now)
                    externalId?.let { provider.fetch(it, query, want) }
                }
                breaker?.recordSuccess(provider.id)
                anySucceeded = true
                if (titles == null) continue
                if (want.order && adaptations.isEmpty()) adaptations = titles.adaptations
                if (want.order && order == null && titles.hasOrder) order = titles
                if (want.recommendations && recommendations == null && titles.recommendations.isNotEmpty()) {
                    recommendations = titles
                }
                if (finished == null) finished = titles.finished
            } catch (e: Exception) {
                // withTimeout throws a CancellationException subclass: that one is a failure, not our own cancel.
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                breaker?.recordFailure(provider.id)
                logcat(LogPriority.WARN, e) { "Related provider ${provider.id} failed" }
            }
        }

        if (!anySucceeded) return null
        return RelatedTitles(
            chain = order?.chain.orEmpty(),
            sideStories = order?.sideStories.orEmpty(),
            adaptations = adaptations,
            recommendations = recommendations?.recommendations.orEmpty(),
            finished = finished,
        )
    }

    private suspend fun externalIdFor(provider: RelatedProvider, query: RelatedQuery, now: Long): String? {
        query.trackerIds[provider.id]?.let { tracked ->
            // Remembered so a tracker linked later is noticed: the cached answer was for another id.
            if (idStore.get(query.entryId, provider.id)?.externalId != tracked) {
                idStore.put(query.entryId, provider.id, tracked, now)
            }
            return tracked
        }

        val cached = idStore.get(query.entryId, provider.id)
        if (cached != null && (cached.externalId != null || now - cached.resolvedAt < NO_MATCH_TTL)) {
            return cached.externalId
        }

        val resolved = provider.resolve(query)
        idStore.put(query.entryId, provider.id, resolved, now)
        return resolved
    }

    companion object {
        /** A "no match" is retried after a while, titles get added to the services over time. */
        val NO_MATCH_TTL = 30.days.inWholeMilliseconds

        /** One provider, one entry: the search plus the few requests of the walk. Longer means it is down. */
        val PROVIDER_TIMEOUT_MILLIS = 30.seconds.inWholeMilliseconds
    }
}
