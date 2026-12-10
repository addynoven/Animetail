package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.service.GraphRelatedProvider
import tachiyomi.domain.related.service.RelatedProviderChain

class GraphRelatedProviderTest {

    private fun provider(api: FakeGraphApi, adult: Boolean = false) =
        GraphRelatedProvider("fake", api, allowAdult = { adult })

    private fun query(title: String, trackerIds: Map<String, String> = emptyMap()) =
        RelatedQuery(1, RelatedEntryType.ANIME, title, trackerIds = trackerIds)

    @Test
    fun `a standalone title shows no watch order and costs the search plus the root`() = runTest {
        val api = FakeGraphApi.standalone(recommendations = listOf(FakeGraphApi.rec("r1")))
        val store = MemoryTitlesStore()

        val result = RelatedProviderChain(listOf(provider(api)), store).fetch(query("Lonely Movie"), now = 0)!!

        result.hasOrder shouldBe false
        result.chain shouldBe emptyList()
        result.sideStories shouldBe emptyList()
        result.recommendations.map { it.externalId } shouldBe listOf("r1")
        // 1 search + 1 root. No walk.
        api.calls shouldBe 2
        (api.calls <= 2) shouldBe true
    }

    @Test
    fun `a standalone title with a tracker id costs one request`() = runTest {
        val api = FakeGraphApi.standalone()

        RelatedProviderChain(listOf(provider(api)), MemoryTitlesStore())
            .fetch(query("Lonely Movie", mapOf("fake" to "9")), now = 0)

        api.searches shouldBe 0
        api.calls shouldBe 1
    }

    @Test
    fun `a franchise costs at most four requests however long it is`() = runTest {
        for (seasons in listOf(2, 4, 8, 20)) {
            for (start in listOf(1, seasons / 2 + 1, seasons)) {
                val api = FakeGraphApi.franchise(seasons)
                val result = RelatedProviderChain(listOf(provider(api)), MemoryTitlesStore())
                    .fetch(query("Show $start", mapOf("fake" to start.toString())), now = 0)!!

                // The id is a tracker id here, so there is no search: root + 2 hops.
                (api.calls <= 3) shouldBe true
                result.hasOrder shouldBe true
            }
        }
    }

    @Test
    fun `with the title search a franchise is still within four requests`() = runTest {
        val api = FakeGraphApi.franchise(10)

        val result = RelatedProviderChain(listOf(provider(api)), MemoryTitlesStore())
            .fetch(query("Show 1"), now = 0)!!

        api.searches shouldBe 1
        (api.calls <= 4) shouldBe true
        // Seasons 1..4: the root and three seasons forward.
        result.chain.map { it.externalId } shouldBe listOf("1", "2", "3", "4")
        result.chain.first().kind shouldBe RelatedKind.CURRENT
    }

    @Test
    fun `a four season franchise is complete from the first season`() = runTest {
        val api = FakeGraphApi.franchise(4)

        val result = RelatedProviderChain(listOf(provider(api)), MemoryTitlesStore())
            .fetch(query("Show 1"), now = 0)!!

        result.chain.map { it.externalId } shouldBe listOf("1", "2", "3", "4")
        (api.calls <= 4) shouldBe true
    }

    @Test
    fun `the root asks for recommendations only when they are wanted`() = runTest {
        val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))

        val result = provider(api).fetch("2", query("Show 2"), RelatedWant(order = true, recommendations = false))

        api.recommendationFlags.first() shouldBe false
        result.recommendations shouldBe emptyList()
        result.hasOrder shouldBe true
    }

    @Test
    fun `when only recommendations are wanted nothing is walked`() = runTest {
        val api = FakeGraphApi.franchise(6, recommendations = listOf(FakeGraphApi.rec("r1")))

        val result = provider(api).fetch("3", query("Show 3"), RelatedWant(order = false, recommendations = true))

        api.calls shouldBe 1
        result.chain shouldBe emptyList()
        result.recommendations.map { it.externalId } shouldBe listOf("r1")
    }

    @Test
    fun `adult titles stay out unless the content warning allows them`() = runTest {
        val adult = FakeGraphApi.rec("r2").copy(isAdult = true)
        val api = FakeGraphApi.standalone(recommendations = listOf(FakeGraphApi.rec("r1"), adult))

        provider(api, adult = false).fetch("9", query("Lonely Movie"), RelatedWant.ALL)
            .recommendations.map { it.externalId } shouldBe listOf("r1")
        provider(api, adult = true).fetch("9", query("Lonely Movie"), RelatedWant.ALL)
            .recommendations.map { it.externalId } shouldBe listOf("r1", "r2")
    }

    @Test
    fun `the status of the root is passed on`() = runTest {
        val airing = provider(FakeGraphApi.standalone(finished = false))
        airing.fetch("9", query("x"), RelatedWant.ALL).finished shouldBe false
        val done = provider(FakeGraphApi.standalone(finished = true))
        done.fetch("9", query("x"), RelatedWant.ALL).finished shouldBe true
    }
}
