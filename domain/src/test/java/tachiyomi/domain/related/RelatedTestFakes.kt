package tachiyomi.domain.related

import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.repository.RelatedTitlesStore
import tachiyomi.domain.related.service.GraphCandidate
import tachiyomi.domain.related.service.GraphNode
import tachiyomi.domain.related.service.RelatedGraphApi
import tachiyomi.domain.related.service.ResolvedId

/** An in-memory cache, like the database one. */
internal class MemoryTitlesStore : RelatedTitlesStore {
    val ids = mutableMapOf<Pair<Long, String>, ResolvedId>()
    val titles = mutableMapOf<Long, RelatedTitles>()
    val expiresAt = mutableMapOf<Long, Long>()
    var writes = 0

    override suspend fun get(entryId: Long, providerId: String) = ids[entryId to providerId]

    override suspend fun put(entryId: Long, providerId: String, externalId: String?, resolvedAt: Long) {
        ids[entryId to providerId] = ResolvedId(externalId, resolvedAt)
    }

    override suspend fun getExpiresAt(entryId: Long): Long? = expiresAt[entryId]

    override suspend fun read(entryId: Long): RelatedTitles = titles[entryId] ?: RelatedTitles.EMPTY

    override suspend fun replace(entryId: Long, titles: RelatedTitles, fetchedAt: Long, expiresAt: Long) {
        writes++
        this.titles[entryId] = titles
        this.expiresAt[entryId] = expiresAt
    }
}

/**
 * A fake AniList: every call of [RelatedGraphApi] is one request and is counted. [nodes] holds the graph by
 * external id, [searchResult] what a title search finds.
 */
internal class FakeGraphApi(
    private val nodes: Map<String, GraphNode>,
    private val searchResult: List<GraphCandidate> = emptyList(),
    var failing: Boolean = false,
) : RelatedGraphApi {

    var searches = 0
    val nodeRequests = mutableListOf<List<String>>()
    val recommendationFlags = mutableListOf<Boolean>()

    /** Every request that went out. */
    val calls: Int
        get() = searches + nodeRequests.size

    override suspend fun search(query: RelatedQuery): List<GraphCandidate> {
        searches++
        if (failing) error("AniList is down")
        return searchResult
    }

    override suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode> {
        nodeRequests += ids
        recommendationFlags += withRecommendations
        if (failing) error("AniList is down")
        return ids.mapNotNull { nodes[it] }
    }

    companion object {
        fun media(id: String, title: String = "Show $id", kind: RelatedKind = RelatedKind.OTHER, year: Int? = null) =
            RelatedMedia("fake", id, title, format = "TV", year = year, kind = kind)

        fun rec(id: String) = media(id, "Recommended $id", RelatedKind.RECOMMENDATION)

        /** Seasons 1..[count] chained both ways, season 1 carrying [recommendations]. */
        fun franchise(
            count: Int,
            recommendations: List<RelatedMedia> = emptyList(),
            finished: Boolean? = true,
        ): FakeGraphApi {
            val seasons = (1..count).map { media(it.toString(), "Show $it", year = 2000 + it) }
            val nodes = seasons.mapIndexed { i, season ->
                season.externalId to GraphNode(
                    media = season.copy(kind = RelatedKind.CURRENT),
                    edges = buildList {
                        if (i > 0) {
                            add(RelationEdge(RelatedKind.PREQUEL, seasons[i - 1].copy(kind = RelatedKind.PREQUEL)))
                        }
                        if (i < seasons.lastIndex) {
                            add(RelationEdge(RelatedKind.SEQUEL, seasons[i + 1].copy(kind = RelatedKind.SEQUEL)))
                        }
                    },
                    recommendations = recommendations,
                    finished = finished,
                )
            }.toMap()
            return FakeGraphApi(nodes, listOf(GraphCandidate("1", listOf("Show 1"))))
        }

        /** A movie with no relations at all. */
        fun standalone(
            recommendations: List<RelatedMedia> = emptyList(),
            finished: Boolean? = true,
        ): FakeGraphApi {
            val movie = media("9", "Lonely Movie").copy(kind = RelatedKind.CURRENT)
            return FakeGraphApi(
                nodes = mapOf("9" to GraphNode(movie, emptyList(), recommendations, finished)),
                searchResult = listOf(GraphCandidate("9", listOf("Lonely Movie"))),
            )
        }
    }
}
