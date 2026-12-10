package tachiyomi.domain.related.service

import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant
import kotlin.time.Duration.Companion.days

/**
 * Asks the providers one by one and keeps the first answer for each section: the order
 * (chain and side stories) and the recommendations. Stops once every section that was asked for
 * is filled.
 *
 * The extension's own relations are tier 1 and the keyword search is the last tier; both are run by
 * [RelatedTitlesOrchestrator], which only calls this chain for what the extension could not give.
 */
class RelatedProviderChain(
    private val providers: List<RelatedProvider>,
    private val idStore: RelatedIdStore,
) {

    /**
     * @return `null` when every provider failed, so the caller does not cache a result that
     * is only "we could not reach anyone". An empty [RelatedTitles] is a real "nothing found".
     */
    suspend fun fetch(query: RelatedQuery, now: Long, want: RelatedWant = RelatedWant.ALL): RelatedTitles? {
        var order: RelatedTitles? = null
        var recommendations: RelatedTitles? = null
        var anySucceeded = providers.isEmpty()
        var finished: Boolean? = null

        for (provider in providers) {
            if ((order != null || !want.order) && (recommendations != null || !want.recommendations)) break
            try {
                val externalId = externalIdFor(provider, query, now)
                if (externalId == null) {
                    anySucceeded = true
                    continue
                }
                val titles = provider.fetch(externalId, query, want)
                anySucceeded = true
                if (want.order && order == null && titles.hasOrder) order = titles
                if (want.recommendations && recommendations == null && titles.recommendations.isNotEmpty()) {
                    recommendations = titles
                }
                if (finished == null) finished = titles.finished
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logcat(LogPriority.WARN, e) { "Related provider ${provider.id} failed" }
            }
        }

        if (!anySucceeded) return null
        return RelatedTitles(
            chain = order?.chain.orEmpty(),
            sideStories = order?.sideStories.orEmpty(),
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

    private companion object {
        /** A "no match" is retried after a while, titles get added to the services over time. */
        val NO_MATCH_TTL = 30.days.inWholeMilliseconds
    }
}
