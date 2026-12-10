package tachiyomi.domain.related

import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia

/** One link of a provider's relation graph: [media] relates to the node the edge belongs to as [kind]. */
data class RelationEdge(val kind: RelatedKind, val media: RelatedMedia)

/** The result of [FranchiseOrder.walk]. */
data class Franchise(
    /** Prequels (oldest first), the root marked [RelatedKind.CURRENT], then sequels. */
    val chain: List<RelatedMedia>,
    /** Everything else that belongs to the franchise. */
    val sideStories: List<RelatedMedia>,
)

/**
 * Turns a provider's relation graph into a watch/read order: follows PREQUEL edges back to the
 * first part and SEQUEL edges forward to the last, and gathers every other relation as a side
 * story so none is lost.
 */
object FranchiseOrder {

    /** Extra relation kinds a provider hands over. Prequel and sequel edges outside the main line end up here too. */
    private val SIDE_KINDS = setOf(
        RelatedKind.PARENT,
        RelatedKind.SIDE_STORY,
        RelatedKind.SPIN_OFF,
        RelatedKind.ALTERNATIVE,
        RelatedKind.ADAPTATION,
        RelatedKind.SUMMARY,
        RelatedKind.OTHER,
    )

    private val FORMAT_RANK = listOf("TV", "TV_SHORT", "MOVIE", "MANGA", "NOVEL", "ONA", "OVA", "SPECIAL")

    /**
     * @param edgesOf the relations of one node. Called at most [maxRequests] times (it is a network
     * call for most providers), the first time for [root] itself.
     */
    suspend fun walk(
        root: RelatedMedia,
        maxRequests: Int = DEFAULT_MAX_REQUESTS,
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
                if (isMainLine || (!isChainKind && edge.kind !in SIDE_KINDS)) continue
                sideStories.putIfAbsent(edge.media.externalId, edge.media.copy(kind = sideKind(edge.kind)))
            }
        }

        // Walks one direction, root excluded. Returns the nodes in the order they were found.
        suspend fun walkDirection(
            kind: RelatedKind,
            rootEdges: List<RelationEdge>,
            preferLater: Boolean,
        ): List<RelatedMedia> {
            val found = mutableListOf<RelatedMedia>()
            var currentEdges = rootEdges
            while (true) {
                val candidates = currentEdges.filter { it.kind == kind && it.media.externalId !in visited }
                val next = pickMain(candidates, preferLater)
                // The root's side stories are collected once, below. Later nodes' are collected here.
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

        // Main-line edges of the root were consumed by the walks, everything else of the root is a side story.
        val rootMainLine = setOf(prequels.firstOrNull(), sequels.firstOrNull()).filterNotNull().map { it.externalId }
        collectSideStories(rootEdges.filterNot { it.media.externalId in rootMainLine }, mainLine = null)

        val chainIds = (prequels + sequels).map { it.externalId }.toSet() + root.externalId
        return Franchise(
            chain = prequels.asReversed() + root.copy(kind = RelatedKind.CURRENT) + sequels,
            sideStories = sideStories.values.filter { it.externalId !in chainIds },
        )
    }

    /** Prequel and sequel edges off the main line (a second sequel, say) are told apart as side stories. */
    private fun sideKind(kind: RelatedKind): RelatedKind = when (kind) {
        RelatedKind.PREQUEL, RelatedKind.SEQUEL -> RelatedKind.SIDE_STORY
        else -> kind
    }

    /**
     * Several prequels or sequels (a movie and the next season): follow the main format first (TV before
     * movies, OVAs and specials), then the closest in time.
     */
    private fun pickMain(candidates: List<RelationEdge>, preferLater: Boolean): RelationEdge? {
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareBy<RelationEdge> { rank(it.media.format) }
                .thenBy { if (preferLater) -(it.media.year ?: 0) else (it.media.year ?: Int.MAX_VALUE) },
        ).first()
    }

    private fun rank(format: String?): Int {
        val index = FORMAT_RANK.indexOf(format)
        return if (index == -1) FORMAT_RANK.size else index
    }

    const val DEFAULT_MAX_REQUESTS = 12
}
