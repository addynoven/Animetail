package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia

class FranchiseOrderTest {

    private fun media(id: String, format: String = "TV", year: Int? = null) = RelatedMedia(
        providerId = "test",
        externalId = id,
        title = "Title $id",
        format = format,
        year = year,
        kind = RelatedKind.OTHER,
    )

    private fun edge(kind: RelatedKind, target: RelatedMedia) = RelationEdge(kind, target)

    private class Graph(val edges: Map<String, List<RelationEdge>>) {
        val requested = mutableListOf<String>()

        /** Requests made, one per batch. */
        var calls = 0
        val edgesOf: suspend (List<RelatedMedia>) -> Map<String, List<RelationEdge>> = { batch ->
            calls++
            requested += batch.map { it.externalId }
            batch.associate { it.externalId to edges[it.externalId].orEmpty() }
        }

        /** The same graph one node per request, for the reference walk. */
        val singleEdgesOf: suspend (RelatedMedia) -> List<RelationEdge> = {
            calls++
            requested += it.externalId
            edges[it.externalId].orEmpty()
        }
    }

    private val s1 = media("1", year = 2010)
    private val s2 = media("2", year = 2012)
    private val s3 = media("3", year = 2014)

    // 1 <-> 2 <-> 3, relations given in both directions like AniList does.
    private fun chainGraph(extra: Map<String, List<RelationEdge>> = emptyMap()): Graph {
        val base = mapOf(
            "1" to listOf(edge(RelatedKind.SEQUEL, s2)),
            "2" to listOf(edge(RelatedKind.PREQUEL, s1), edge(RelatedKind.SEQUEL, s3)),
            "3" to listOf(edge(RelatedKind.PREQUEL, s2)),
        )
        return Graph(base.mapValues { (id, edges) -> edges + extra[id].orEmpty() } + extra.filterKeys { it !in base })
    }

    @Test
    fun `from the middle season it lists prequel, here and sequel in order`() = runTest {
        val result = FranchiseOrder.walk(s2, edgesOf = chainGraph().edgesOf)

        result.chain.map { it.externalId } shouldBe listOf("1", "2", "3")
        result.chain.map { it.kind } shouldBe listOf(RelatedKind.PREQUEL, RelatedKind.CURRENT, RelatedKind.SEQUEL)
        result.sideStories shouldBe emptyList()
    }

    @Test
    fun `from the last season it walks all the way back`() = runTest {
        val result = FranchiseOrder.walk(s3, edgesOf = chainGraph().edgesOf)

        result.chain.map { it.externalId } shouldBe listOf("1", "2", "3")
        result.chain.last().kind shouldBe RelatedKind.CURRENT
    }

    @Test
    fun `a standalone title is a chain of itself`() = runTest {
        val result = FranchiseOrder.walk(s1, edgesOf = Graph(emptyMap()).edgesOf)

        result.chain.map { it.kind } shouldBe listOf(RelatedKind.CURRENT)
        result.sideStories shouldBe emptyList()
    }

    @Test
    fun `side stories and spin-offs of every season are collected, none is lost`() = runTest {
        val ova = media("ova", format = "OVA")
        val spinOff = media("spin", year = 2013)
        val movie = media("movie", format = "MOVIE")
        val graph = chainGraph(
            mapOf(
                "1" to listOf(edge(RelatedKind.SIDE_STORY, ova)),
                "3" to listOf(edge(RelatedKind.SPIN_OFF, spinOff)),
                "2" to listOf(edge(RelatedKind.ALTERNATIVE, movie)),
            ),
        )

        val result = FranchiseOrder.walk(s2, edgesOf = graph.edgesOf)

        result.sideStories.map { it.externalId }.toSet() shouldBe setOf("ova", "spin", "movie")
        result.sideStories.associate { it.externalId to it.kind } shouldBe mapOf(
            "ova" to RelatedKind.SIDE_STORY,
            "spin" to RelatedKind.SPIN_OFF,
            "movie" to RelatedKind.ALTERNATIVE,
        )
    }

    @Test
    fun `two sequels follow the TV season and keep the movie as a side story`() = runTest {
        val movie = media("movie", format = "MOVIE", year = 2011)
        val graph = chainGraph(mapOf("1" to listOf(edge(RelatedKind.SEQUEL, movie))))

        val result = FranchiseOrder.walk(s1, edgesOf = graph.edgesOf)

        result.chain.map { it.externalId } shouldBe listOf("1", "2", "3")
        result.sideStories.map { it.externalId } shouldBe listOf("movie")
        result.sideStories.single().kind shouldBe RelatedKind.SIDE_STORY
    }

    @Test
    fun `a cycle in the data does not loop`() = runTest {
        val graph = Graph(
            mapOf(
                "1" to listOf(edge(RelatedKind.SEQUEL, s2), edge(RelatedKind.PREQUEL, s2)),
                "2" to listOf(edge(RelatedKind.SEQUEL, s1), edge(RelatedKind.PREQUEL, s1)),
            ),
        )

        val result = FranchiseOrder.walk(s1, edgesOf = graph.edgesOf)

        result.chain.map { it.externalId }.sorted() shouldBe listOf("1", "2")
    }

    @Test
    fun `it stops asking after the request budget`() = runTest {
        val nodes = (1..30).map { media(it.toString(), year = 2000 + it) }
        val edges = nodes.indices.associate { i ->
            nodes[i].externalId to buildList {
                if (i > 0) add(edge(RelatedKind.PREQUEL, nodes[i - 1]))
                if (i < nodes.lastIndex) add(edge(RelatedKind.SEQUEL, nodes[i + 1]))
            }
        }
        val graph = Graph(edges)

        FranchiseOrder.walk(nodes[0], maxRequests = 5, edgesOf = graph.edgesOf)

        graph.calls shouldBe 5
    }

    @Test
    fun `the open entry is never repeated as a side story`() = runTest {
        val graph = chainGraph(mapOf("2" to listOf(edge(RelatedKind.SIDE_STORY, s2), edge(RelatedKind.SPIN_OFF, s1))))

        val result = FranchiseOrder.walk(s2, edgesOf = graph.edgesOf)

        result.sideStories shouldBe emptyList()
    }

    // A long chain 1..8 with a movie and an OVA hanging off, and relations given both ways like AniList does.
    private fun longGraph(): Graph {
        val nodes = (1..8).map { media(it.toString(), year = 2000 + it) }
        val movie = media("movie", format = "MOVIE", year = 2003)
        val ova = media("ova", format = "OVA", year = 2005)
        val edges = nodes.indices.associate { i ->
            nodes[i].externalId to buildList {
                if (i > 0) add(edge(RelatedKind.PREQUEL, nodes[i - 1]))
                if (i < nodes.lastIndex) add(edge(RelatedKind.SEQUEL, nodes[i + 1]))
                if (i == 2) add(edge(RelatedKind.SEQUEL, movie))
                if (i == 4) add(edge(RelatedKind.SIDE_STORY, ova))
            }
        }
        return Graph(edges)
    }

    @Test
    fun `the batched walk gives the order the one-node-at-a-time walk gives`() = runTest {
        val roots = listOf("1", "3", "4", "8").map { media(it, year = 2000 + it.toInt()) }
        for (root in roots) {
            val sequentialGraph = longGraph()
            val batchedGraph = longGraph()

            val sequential = ReferenceWalk.walk(root, 30, sequentialGraph.singleEdgesOf)
            val batched = FranchiseOrder.walk(root, 30, batchedGraph.edgesOf)

            batched.chain.map { it.externalId to it.kind } shouldBe sequential.chain.map { it.externalId to it.kind }
            // Both sides are looked up together, so the side stories are found in another order.
            batched.sideStories.map { it.externalId to it.kind }.sortedBy { it.first } shouldBe
                sequential.sideStories.map { it.externalId to it.kind }.sortedBy { it.first }
        }
    }

    @Test
    fun `a hop looks both ways at once so a middle season costs the longer side, not both`() = runTest {
        val sequentialGraph = longGraph()
        val batchedGraph = longGraph()
        val root = media("4", year = 2004)

        ReferenceWalk.walk(root, 30, sequentialGraph.singleEdgesOf)
        FranchiseOrder.walk(root, 30, batchedGraph.edgesOf)

        // Season 4 of 8: 3 seasons back, 4 forward. One node per request needs a request for every season, 8.
        (batchedGraph.calls < sequentialGraph.calls) shouldBe true
        // The root, then one batch per hop until the longer side ends.
        batchedGraph.calls shouldBe 5
    }

    @Test
    fun `the default budget reaches three seasons each way in three requests`() = runTest {
        val graph = longGraph()

        val result = FranchiseOrder.walk(media("4", year = 2004), edgesOf = graph.edgesOf)

        graph.calls shouldBe FranchiseOrder.DEFAULT_MAX_REQUESTS
        result.chain.map { it.externalId } shouldBe listOf("1", "2", "3", "4", "5", "6", "7")
    }

    @Test
    fun `a standalone title costs one request`() = runTest {
        val graph = Graph(emptyMap())

        FranchiseOrder.walk(s1, edgesOf = graph.edgesOf)

        graph.calls shouldBe 1
    }
}
