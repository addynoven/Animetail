package tachiyomi.domain.related.service

import tachiyomi.domain.related.RelatedCachePolicy
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.repository.RelatedTitlesStore

/**
 * Decides which service answers which section, so the cheap and exact ones go first and nothing runs
 * when an upper tier already gave data.
 *
 * Watch order, first that yields a chain:
 * 1. the extension's own relations;
 * 2. the providers (AniList, Jikan, Kitsu, MangaUpdates, in that order). Keyword search never contributes: it cannot
 *    give an order. The adaptations come with the order, from the first provider that has any.
 *
 * Recommendations, first non-empty tier:
 * 1. the extension (typed "Recommendations" groups and the source website's suggestions);
 * 2. the providers;
 * 3. keyword search in the source, the last resort.
 *
 * The providers' answer is cached ([RelatedCachePolicy]); a fresh cache costs no request at all. Entry
 * kinds (anime, manga, novel) differ only in their [store] and providers, [L] is the entry type the UI shows
 * for what the extension and the keyword search return.
 */
class RelatedTitlesOrchestrator<L>(
    private val providers: List<RelatedProvider>,
    private val store: RelatedTitlesStore,
    /** Shared by every orchestrator of the app so a provider that is down is skipped everywhere. */
    private val breaker: ProviderCircuitBreaker? = null,
) {

    class Request<L>(
        val query: RelatedQuery,
        val now: Long,
        val forceRefresh: Boolean = false,
        /** The sections the user has turned on. A section that is off costs nothing. */
        val sections: RelatedWant = RelatedWant.ALL,
        /** Tier 1 of the order: the extension gave prequels, sequels or the like. */
        val extensionHasOrder: Boolean,
        /** Tier 1 of the recommendations. Only called once, first. */
        val extensionRecommendations: suspend () -> List<L>,
        /** The last tier of the recommendations, `null` when the user turned it off. Called at most once. */
        val keywordSearch: (suspend () -> List<L>)?,
    )

    class Result<L>(
        /** What the providers know, cached or fresh. */
        val titles: RelatedTitles,
        val extensionRecommendations: List<L>,
        val keywordRecommendations: List<L>,
    )

    suspend fun run(request: Request<L>): Result<L> {
        val extensionRecommendations = when {
            request.sections.recommendations -> request.extensionRecommendations()
            else -> emptyList()
        }
        val want = RelatedWant(
            order = request.sections.order && !request.extensionHasOrder,
            recommendations = request.sections.recommendations && extensionRecommendations.isEmpty(),
        )

        val titles = if (want.any && providers.isNotEmpty()) providerTitles(request, want) else RelatedTitles.EMPTY

        val recommendationsFilled = extensionRecommendations.isNotEmpty() || titles.recommendations.isNotEmpty()
        val keywordSearch = request.keywordSearch
        val keyword = if (request.sections.recommendations && !recommendationsFilled && keywordSearch != null) {
            keywordSearch()
        } else {
            emptyList()
        }
        return Result(titles, extensionRecommendations, keyword)
    }

    private suspend fun providerTitles(request: Request<L>, want: RelatedWant): RelatedTitles {
        val entryId = request.query.entryId
        val expiresAt = store.getExpiresAt(entryId)
        if (!request.forceRefresh && expiresAt != null && request.now < expiresAt && !trackerChanged(request.query)) {
            return store.read(entryId)
        }

        // Every provider failed or is skipped by the breaker: keep showing the old answer, the next open tries again.
        val fetched = RelatedProviderChain(providers, store, breaker).fetch(request.query, request.now, want)
            ?: return store.read(entryId)
        store.replace(entryId, fetched, request.now, request.now + RelatedCachePolicy.ttlMillis(fetched))
        return fetched
    }

    /** A tracker linked after the answer was cached points to an id the cache was not made for. */
    private suspend fun trackerChanged(query: RelatedQuery): Boolean = providers.any { provider ->
        val tracked = query.trackerIds[provider.id] ?: return@any false
        store.get(query.entryId, provider.id)?.externalId != tracked
    }
}
