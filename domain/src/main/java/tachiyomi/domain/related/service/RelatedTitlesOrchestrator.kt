package tachiyomi.domain.related.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import tachiyomi.domain.related.RelatedCachePolicy
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.repository.RelatedTitlesStore

/**
 * Asks the services for the order and the recommendations of one entry. The tiers do not wait for each other and
 * none of them is skipped because another one answered; one that fails or times out just gives nothing.
 *
 * Watch order, first that yields a chain:
 * 1. the extension's own relations;
 * 2. the providers (AniList, Jikan, Kitsu, MangaUpdates, in that order). Keyword search never contributes: it cannot
 *    give an order. The adaptations come with the order, from the first provider that has any.
 *
 * Recommendations, all four at once, shown in this order:
 * 1. the extension (typed "Recommendations" groups and the source website's suggestions);
 * 2. keyword search in the same source (the title, the original title and their words);
 * 3. a genre search in the same source, with the extension's own genre filter;
 * 4. the providers (titles only; a tap looks them up in the source).
 *
 * The providers' answer is cached ([RelatedCachePolicy]); a fresh cache costs no request at all. Entry
 * kinds (anime, manga, novel) differ only in their [store] and providers, [L] is the entry type the UI shows
 * for what the extension and the source searches return.
 *
 * The extension, the keyword search and the genre search all hit the same website at once. The keyword search
 * already sends one request per word, so a site that limits requests can answer some with an error; each tier
 * absorbs that on its own.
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
        /** Tier 1 of the recommendations. Only called once. */
        val extensionRecommendations: suspend () -> List<L>,
        /** Tier 2 of the recommendations, `null` when the user turned it off. Called at most once. */
        val keywordSearch: (suspend () -> List<L>)?,
        /** Tier 3 of the recommendations, `null` when the source has no usable genre filter. Called at most once. */
        val genreSearch: (suspend () -> List<L>)? = null,
    )

    class Result<L>(
        /** What the providers know, cached or fresh. */
        val titles: RelatedTitles,
        val extensionRecommendations: List<L>,
        val keywordRecommendations: List<L>,
        val genreRecommendations: List<L> = emptyList(),
    )

    suspend fun run(request: Request<L>): Result<L> = coroutineScope {
        val recommendations = request.sections.recommendations
        val extension = async { if (recommendations) guarded { request.extensionRecommendations() } else emptyList() }
        val keyword = async { request.keywordSearch?.takeIf { recommendations }?.let { guarded(it) }.orEmpty() }
        val genre = async { request.genreSearch?.takeIf { recommendations }?.let { guarded(it) }.orEmpty() }

        val want = RelatedWant(order = request.sections.order && !request.extensionHasOrder, recommendations = recommendations)
        val titles = async {
            if (want.any && providers.isNotEmpty()) {
                guarded({ providerTitles(request, want) }, RelatedTitles.EMPTY)
            } else {
                RelatedTitles.EMPTY
            }
        }
        Result(titles.await(), extension.await(), keyword.await(), genre.await())
    }

    /** A tier that throws gives nothing and does not stop the others. */
    private suspend fun <T> guarded(block: suspend () -> T, fallback: T): T {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallback
        }
    }

    private suspend fun guarded(block: suspend () -> List<L>): List<L> = guarded(block, emptyList())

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
