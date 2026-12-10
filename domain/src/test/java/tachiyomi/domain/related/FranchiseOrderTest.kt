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
        val edgesOf: suspend (RelatedMedia) -> List<RelationEdge> = {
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

        graph.requested.size shouldBe 5
    }

    @Test
    fun `the open entry is never repeated as a side story`() = runTest {
        val graph = chainGraph(mapOf("2" to listOf(edge(RelatedKind.SIDE_STORY, s2), edge(RelatedKind.SPIN_OFF, s1))))

        val result = FranchiseOrder.walk(s2, edgesOf = graph.edgesOf)

        result.sideStories shouldBe emptyList()
    }
}
