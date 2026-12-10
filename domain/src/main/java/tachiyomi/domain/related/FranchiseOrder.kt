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
    internal val SIDE_KINDS = setOf(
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
     * Walks the relation graph one level at a time. The next prequel and the next sequel are looked up
     * together, so each hop is one batched request however many directions are still open, and a franchise
     * costs the root plus its longest side, not the sum of both.
     *
     * @param edgesOf the relations of a batch of nodes, keyed by external id. Called at most [maxRequests]
     * times (it is a network call for most providers), the first time for [root] alone. A node that is
     * missing from the map has no relations.
     */
    suspend fun walk(
        root: RelatedMedia,
        maxRequests: Int = DEFAULT_MAX_REQUESTS,
        edgesOf: suspend (List<RelatedMedia>) -> Map<String, List<RelationEdge>>,
    ): Franchise {
        var requests = 0
        val visited = mutableSetOf(root.externalId)
        val sideStories = LinkedHashMap<String, RelatedMedia>()

        suspend fun edges(nodes: List<RelatedMedia>): Map<String, List<RelationEdge>> {
            if (requests >= maxRequests || nodes.isEmpty()) return emptyMap()
            requests++
            return edgesOf(nodes).mapValues { (_, edges) -> edges.filter { it.media.externalId != root.externalId } }
        }

        fun collectSideStories(edges: List<RelationEdge>, mainLine: RelationEdge?) {
            for (edge in edges) {
                val isMainLine = edge === mainLine
                val isChainKind = edge.kind == RelatedKind.PREQUEL || edge.kind == RelatedKind.SEQUEL
                if (isMainLine || (!isChainKind && edge.kind !in SIDE_KINDS)) continue
                sideStories.putIfAbsent(edge.media.externalId, edge.media.copy(kind = sideKind(edge.kind)))
            }
        }

        class Direction(val kind: RelatedKind, val preferLater: Boolean) {
            var edges: List<RelationEdge> = emptyList()
            val found = mutableListOf<RelatedMedia>()
            var pending: RelatedMedia? = null
            var done = false

            /** Picks the next node of the line from the edges of the last one. */
            fun step() {
                val candidates = edges.filter { it.kind == kind && it.media.externalId !in visited }
                val next = pickMain(candidates, preferLater)
                // The root's side stories are collected once, below. Later nodes' are collected here.
                if (found.isNotEmpty()) collectSideStories(edges, next)
                if (next == null) {
                    done = true
                    pending = null
                } else {
                    visited += next.media.externalId
                    found += next.media.copy(kind = kind)
                    pending = next.media
                }
            }
        }

        val rootEdges = edges(listOf(root))[root.externalId].orEmpty()
        val prequels = Direction(RelatedKind.PREQUEL, preferLater = true).also { it.edges = rootEdges }
        val sequels = Direction(RelatedKind.SEQUEL, preferLater = false).also { it.edges = rootEdges }
        val directions = listOf(prequels, sequels)

        while (directions.any { !it.done }) {
            directions.filter { !it.done }.forEach { it.step() }
            val open = directions.filter { !it.done }
            if (open.isEmpty()) break
            val batch = edges(open.map { checkNotNull(it.pending) }.distinctBy { it.externalId })
            open.forEach { it.edges = batch[checkNotNull(it.pending).externalId].orEmpty() }
        }

        // Main-line edges of the root were consumed by the walks, everything else of the root is a side story.
        val rootMainLine = listOfNotNull(prequels.found.firstOrNull(), sequels.found.firstOrNull())
            .map { it.externalId }
        collectSideStories(rootEdges.filterNot { it.media.externalId in rootMainLine }, mainLine = null)

        val chainIds = (prequels.found + sequels.found).map { it.externalId }.toSet() + root.externalId
        return Franchise(
            chain = prequels.found.asReversed() + root.copy(kind = RelatedKind.CURRENT) + sequels.found,
            sideStories = sideStories.values.filter { it.externalId !in chainIds },
        )
    }

    /** Prequel and sequel edges off the main line (a second sequel, say) are told apart as side stories. */
    internal fun sideKind(kind: RelatedKind): RelatedKind = when (kind) {
        RelatedKind.PREQUEL, RelatedKind.SEQUEL -> RelatedKind.SIDE_STORY
        else -> kind
    }

    /**
     * Several prequels or sequels (a movie and the next season): follow the main format first (TV before
     * movies, OVAs and specials), then the closest in time.
     */
    internal fun pickMain(candidates: List<RelationEdge>, preferLater: Boolean): RelationEdge? {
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

    /**
     * Batched requests: the root, then one per hop. A hop looks one node further in each direction, so three
     * requests reach three seasons either way. With the title search that is the 4 calls an entry may cost.
     */
    const val DEFAULT_MAX_REQUESTS = 3
}
