package tachiyomi.domain.related.service

import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import kotlin.time.Duration.Companion.days

/**
 * Asks the providers one by one and keeps the first answer for each section: the order
 * (chain and side stories) and the recommendations. Stops once both are filled.
 *
 * The extension's own relations are merged in by the UI layer (they come first), and the keyword
 * search stays the last safety net outside the chain.
 */
class RelatedProviderChain(
    private val providers: List<RelatedProvider>,
    private val idStore: RelatedIdStore,
) {

    /**
     * @return `null` when every provider failed, so the caller does not cache a result that
     * is only "we could not reach anyone". An empty [RelatedTitles] is a real "nothing found".
     */
    suspend fun fetch(query: RelatedQuery, now: Long): RelatedTitles? {
        var order: RelatedTitles? = null
        var recommendations: RelatedTitles? = null
        var anySucceeded = providers.isEmpty()

        for (provider in providers) {
            if (order != null && recommendations != null) break
            try {
                val externalId = externalIdFor(provider, query, now)
                if (externalId == null) {
                    anySucceeded = true
                    continue
                }
                val titles = provider.fetch(externalId, query)
                anySucceeded = true
                if (order == null && titles.hasOrder) order = titles
                if (recommendations == null && titles.recommendations.isNotEmpty()) recommendations = titles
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
        )
    }

    private suspend fun externalIdFor(provider: RelatedProvider, query: RelatedQuery, now: Long): String? {
        query.trackerIds[provider.id]?.let { return it }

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
