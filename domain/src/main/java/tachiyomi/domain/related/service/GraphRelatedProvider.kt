package tachiyomi.domain.related.service

import tachiyomi.domain.related.FranchiseOrder
import tachiyomi.domain.related.RelationEdge
import tachiyomi.domain.related.TitleMatcher
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant

/** A title the service found for a search, with every name it knows for it. */
class GraphCandidate(val id: String, val titles: List<String>)

/** One title of the service with its relations. [edges] are already limited to the entry's media family. */
class GraphNode(
    val media: RelatedMedia,
    val edges: List<RelationEdge>,
    val recommendations: List<RelatedMedia> = emptyList(),
    /** `true` when the service says no more is coming soon, `null` when it does not say. */
    val finished: Boolean? = null,
    /** Adaptations of the node and what it is based on, already classified ([RelatedKind.ADAPTATION], [RelatedKind.SOURCE]). */
    val adaptations: List<RelatedMedia> = emptyList(),
)

/**
 * The network side of a service that exposes a relation graph (AniList today). Every function is one
 * request, which is what [GraphRelatedProvider] counts its budget in.
 */
interface RelatedGraphApi {

    /** One request: titles matching the query. */
    suspend fun search(query: RelatedQuery): List<GraphCandidate>

    /**
     * One request however many [ids]: the titles with their relations. [withRecommendations] asks for the
     * recommendations of the nodes as well. Ids the service does not know are left out.
     */
    suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode>
}

/**
 * Turns a [RelatedGraphApi] into a [RelatedProvider]. Per entry it costs at most the search (skipped with a
 * tracker id), the root, and [FranchiseOrder.DEFAULT_MAX_REQUESTS] - 1 batched hops: 4 requests for any franchise.
 * A title with no relations stops after the root, 2 requests with the search, 1 without.
 */
class GraphRelatedProvider(
    override val id: String,
    private val api: RelatedGraphApi,
    private val allowAdult: () -> Boolean,
) : RelatedProvider {

    override suspend fun resolve(query: RelatedQuery): String? {
        val candidates = api.search(query).map { TitleMatcher.Candidate(it.id, it.titles) }
        return TitleMatcher.bestMatch(query.allTitles, candidates)
    }

    override suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant): RelatedTitles {
        if (!want.any) return RelatedTitles.EMPTY
        val adult = allowAdult()

        val known = mutableMapOf<String, GraphNode>()
        val rootNode = api.nodes(listOf(externalId), withRecommendations = want.recommendations).firstOrNull()
            ?: return RelatedTitles.EMPTY
        known[rootNode.media.externalId] = rootNode
        // Some services only give relations for the root: its card falls back to what the entry itself knows.
        val rootMedia = rootNode.media.copy(
            title = rootNode.media.title.ifBlank { query.title },
            coverUrl = rootNode.media.coverUrl ?: query.coverUrl,
        )
        val adaptations = rootNode.adaptations
            .distinctBy { it.externalId }
            .take(MAX_ADAPTATIONS)
            .filterAdult(adult)

        val recommendations = if (want.recommendations) {
            rootNode.recommendations
                .distinctBy { it.externalId }
                .take(MAX_RECOMMENDATIONS)
                .filterAdult(adult)
        } else {
            emptyList()
        }
        if (!want.order) return RelatedTitles(recommendations = recommendations, finished = rootNode.finished)

        // Nothing is requested for a node already known, so a title without prequels and sequels is done here.
        val franchise = FranchiseOrder.walk(rootMedia) { batch ->
            val missing = batch.map { it.externalId }.filter { it !in known }
            if (missing.isNotEmpty()) {
                api.nodes(missing, withRecommendations = false).forEach { known[it.media.externalId] = it }
            }
            batch.associate { it.externalId to known[it.externalId]?.edges.orEmpty() }
        }

        val hasOrder = franchise.chain.size > 1 || franchise.sideStories.isNotEmpty()
        return RelatedTitles(
            chain = if (hasOrder) franchise.chain.filterAdult(adult) else emptyList(),
            sideStories = franchise.sideStories.filterAdult(adult),
            recommendations = recommendations,
            adaptations = adaptations,
            finished = rootNode.finished,
        )
    }

    private fun List<RelatedMedia>.filterAdult(allowAdult: Boolean) =
        if (allowAdult) this else filter { !it.isAdult || it.kind == RelatedKind.CURRENT }

    companion object {
        const val MAX_RECOMMENDATIONS = 12
        const val MAX_ADAPTATIONS = 20
    }
}
