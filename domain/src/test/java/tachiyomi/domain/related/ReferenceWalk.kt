package tachiyomi.domain.related

import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia

/**
 * The walk as it was before batching: one request per node, the prequel side first, then the sequel side.
 * It is the reference [FranchiseOrder.walk] must agree with.
 */
internal object ReferenceWalk {

    suspend fun walk(
        root: RelatedMedia,
        maxRequests: Int,
        edgesOf: suspend (RelatedMedia) -> List<RelationEdge>,
    ): Franchise {
        var requests = 0
        val visited = mutableSetOf(root.externalId)
        val sideStories = LinkedHashMap<String, RelatedMedia>()

        suspend fun edges(node: RelatedMedia): List<RelationEdge> {
            if (requests >= maxRequests) return emptyList()
            requests++
            return edgesOf(node).filter { it.media.externalId != root.externalId }
        }

        fun collectSideStories(edges: List<RelationEdge>, mainLine: RelationEdge?) {
            for (edge in edges) {
                val isMainLine = edge === mainLine
                val isChainKind = edge.kind == RelatedKind.PREQUEL || edge.kind == RelatedKind.SEQUEL
                if (isMainLine || (!isChainKind && edge.kind !in FranchiseOrder.SIDE_KINDS)) continue
                sideStories.putIfAbsent(
                    edge.media.externalId,
                    edge.media.copy(kind = FranchiseOrder.sideKind(edge.kind)),
                )
            }
        }

        suspend fun walkDirection(
            kind: RelatedKind,
            rootEdges: List<RelationEdge>,
            preferLater: Boolean,
        ): List<RelatedMedia> {
            val found = mutableListOf<RelatedMedia>()
            var currentEdges = rootEdges
            while (true) {
                val candidates = currentEdges.filter { it.kind == kind && it.media.externalId !in visited }
                val next = FranchiseOrder.pickMain(candidates, preferLater)
                if (found.isNotEmpty()) collectSideStories(currentEdges, next)
                if (next == null) break
                visited += next.media.externalId
                found += next.media.copy(kind = kind)
                currentEdges = edges(next.media)
            }
            return found
        }

        val rootEdges = edges(root)
        val prequels = walkDirection(RelatedKind.PREQUEL, rootEdges, preferLater = true)
        val sequels = walkDirection(RelatedKind.SEQUEL, rootEdges, preferLater = false)

        val rootMainLine = setOf(prequels.firstOrNull(), sequels.firstOrNull()).filterNotNull().map { it.externalId }
        collectSideStories(rootEdges.filterNot { it.media.externalId in rootMainLine }, mainLine = null)

        val chainIds = (prequels + sequels).map { it.externalId }.toSet() + root.externalId
        return Franchise(
            chain = prequels.asReversed() + root.copy(kind = RelatedKind.CURRENT) + sequels,
            sideStories = sideStories.values.filter { it.externalId !in chainIds },
        )
    }
}
