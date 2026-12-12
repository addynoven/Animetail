package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.service.GraphCandidate
import tachiyomi.domain.related.service.GraphRelatedProvider
import tachiyomi.domain.related.service.RelatedTitlesOrchestrator
import kotlin.time.Duration.Companion.days

class RelatedTitlesOrchestratorTest {

    private val query = RelatedQuery(1, RelatedEntryType.ANIME, "Show 1")

    private val movieQuery = query.copy(title = "Lonely Movie")

    private class Keyword(private val result: List<String> = listOf("keyword hit")) {
        var calls = 0
        val search: suspend () -> List<String> = {
            calls++
            result
        }
    }

    private fun orchestrator(api: FakeGraphApi, store: MemoryTitlesStore = MemoryTitlesStore()) =
        RelatedTitlesOrchestrator<String>(listOf(GraphRelatedProvider("fake", api, allowAdult = { false })), store)

    private fun request(
        keyword: Keyword?,
        extensionHasOrder: Boolean = false,
        extensionRecommendations: List<String> = emptyList(),
        now: Long = 0,
        forceRefresh: Boolean = false,
        sections: RelatedWant = RelatedWant.ALL,
        query: RelatedQuery = this.query,
    ) = RelatedTitlesOrchestrator.Request(
        query = query,
        now = now,
        forceRefresh = forceRefresh,
        sections = sections,
        extensionHasOrder = extensionHasOrder,
        extensionRecommendations = { extensionRecommendations },
        keywordSearch = keyword?.search,
    )

    // --- fallback ordering ---

    @Test
    fun `the keyword search runs beside the extension, neither stops the other`() = runTest {
        val api = FakeGraphApi.franchise(3)
        val keyword = Keyword()

        val result = orchestrator(api).run(request(keyword, extensionRecommendations = listOf("ext rec")))

        keyword.calls shouldBe 1
        result.keywordRecommendations shouldBe listOf("keyword hit")
        result.extensionRecommendations shouldBe listOf("ext rec")
    }

    @Test
    fun `the keyword search runs even when AniList has recommendations`() = runTest {
        val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))
        val keyword = Keyword()

        val result = orchestrator(api).run(request(keyword))

        keyword.calls shouldBe 1
        result.keywordRecommendations shouldBe listOf("keyword hit")
        result.titles.recommendations.map { it.externalId } shouldBe listOf("r1")
    }

    @Test
    fun `the keyword search runs exactly once when every tier above is empty`() = runTest {
        val api = FakeGraphApi.franchise(3, recommendations = emptyList())
        val keyword = Keyword(listOf("a", "b"))

        val result = orchestrator(api).run(request(keyword))

        keyword.calls shouldBe 1
        result.keywordRecommendations shouldBe listOf("a", "b")
    }

    @Test
    fun `the keyword search is the last resort when AniList cannot be reached`() = runTest {
        val api = FakeGraphApi.franchise(3).also { it.failing = true }
        val store = MemoryTitlesStore()
        val keyword = Keyword()

        val result = orchestrator(api, store).run(request(keyword))

        keyword.calls shouldBe 1
        result.keywordRecommendations shouldBe listOf("keyword hit")
        // A failure is not cached as "nothing found".
        store.writes shouldBe 0
    }

    @Test
    fun `the keyword search runs when the title has no match on AniList`() = runTest {
        val api = FakeGraphApi(emptyMap(), searchResult = listOf(GraphCandidate("1", listOf("Something Else"))))
        val keyword = Keyword()

        val result = orchestrator(api).run(request(keyword))

        keyword.calls shouldBe 1
        result.titles.hasOrder shouldBe false
        result.keywordRecommendations shouldBe listOf("keyword hit")
    }

    @Test
    fun `the keyword search never contributes to the watch order`() = runTest {
        val api = FakeGraphApi(emptyMap())

        val result = orchestrator(api).run(request(Keyword()))

        result.titles.chain shouldBe emptyList()
        result.titles.sideStories shouldBe emptyList()
    }

    @Test
    fun `the keyword search does not run when the user turned recommendations off`() = runTest {
        val keyword = Keyword()

        orchestrator(FakeGraphApi(emptyMap()))
            .run(request(keyword, sections = RelatedWant(order = true, recommendations = false)))

        keyword.calls shouldBe 0
    }

    @Test
    fun `a missing keyword tier is just skipped`() = runTest {
        val result = orchestrator(FakeGraphApi(emptyMap())).run(request(keyword = null))

        result.keywordRecommendations shouldBe emptyList()
    }

    @Test
    fun `AniList only walks the order when the extension has no order`() = runTest {
        val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))

        val result = orchestrator(api)
            .run(request(Keyword(), extensionHasOrder = true, query = query.copy(trackerIds = mapOf("fake" to "1"))))

        // Recommendations wanted, order not: one request, no walk.
        api.calls shouldBe 1
        result.titles.chain shouldBe emptyList()
        result.titles.recommendations.map { it.externalId } shouldBe listOf("r1")
    }

    // --- call budget ---

    @Test
    fun `a standalone title costs two requests, one with a tracker id`() = runTest {
        val api = FakeGraphApi.standalone(recommendations = listOf(FakeGraphApi.rec("r1")))
        val result = orchestrator(api).run(request(null, query = movieQuery))
        api.calls shouldBe 2
        result.titles.hasOrder shouldBe false

        val tracked = FakeGraphApi.standalone()
        orchestrator(tracked).run(request(null, query = query.copy(trackerIds = mapOf("fake" to "9"))))
        tracked.calls shouldBe 1
    }

    @Test
    fun `any franchise costs at most four requests`() = runTest {
        val api = FakeGraphApi.franchise(12, recommendations = listOf(FakeGraphApi.rec("r1")))

        orchestrator(api).run(request(null))

        (api.calls <= 4) shouldBe true
    }

    @Test
    fun `an answer inside its time costs nothing`() = runTest {
        val api = FakeGraphApi.franchise(4, recommendations = listOf(FakeGraphApi.rec("r1")), finished = true)
        val store = MemoryTitlesStore()
        val orchestrator = orchestrator(api, store)

        val first = orchestrator.run(request(null, now = 0))
        val callsAfterFirst = api.calls
        val second = orchestrator.run(request(null, now = 1.days.inWholeMilliseconds))

        api.calls shouldBe callsAfterFirst
        second.titles shouldBe first.titles
    }

    @Test
    fun `refresh asks again inside the time`() = runTest {
        val api = FakeGraphApi.franchise(2, finished = true)
        val orchestrator = orchestrator(api)

        orchestrator.run(request(null, now = 0))
        val callsAfterFirst = api.calls
        orchestrator.run(request(null, now = 1, forceRefresh = true))

        (api.calls > callsAfterFirst) shouldBe true
    }

    @Test
    fun `a tracker linked after the answer was cached makes the cache stale`() = runTest {
        val api = FakeGraphApi.franchise(3)
        val orchestrator = orchestrator(api)

        orchestrator.run(request(null, now = 0))
        val callsAfterFirst = api.calls
        // The title search found season 1. Now the user links season 2 on AniList.
        orchestrator.run(request(null, now = 1, query = query.copy(trackerIds = mapOf("fake" to "2"))))

        (api.calls > callsAfterFirst) shouldBe true
    }

    // --- status aware time to live ---

    @Test
    fun `a finished standalone title is kept for a month, an airing one for three days`() = runTest {
        val finished = MemoryTitlesStore()
        orchestrator(FakeGraphApi.standalone(finished = true), finished)
            .run(request(null, now = 1000, query = movieQuery))
        finished.expiresAt[1L] shouldBe 1000 + 30.days.inWholeMilliseconds

        val airing = MemoryTitlesStore()
        orchestrator(FakeGraphApi.standalone(finished = false), airing)
            .run(request(null, now = 1000, query = movieQuery))
        airing.expiresAt[1L] shouldBe 1000 + 3.days.inWholeMilliseconds
    }

    @Test
    fun `a franchise of finished shows is kept a week and an unknown status a week`() = runTest {
        val store = MemoryTitlesStore()
        orchestrator(FakeGraphApi.franchise(3, finished = true), store).run(request(null, now = 0))
        store.expiresAt[1L] shouldBe 7.days.inWholeMilliseconds

        val unknown = MemoryTitlesStore()
        orchestrator(FakeGraphApi.standalone(finished = null), unknown).run(request(null, now = 0, query = movieQuery))
        unknown.expiresAt[1L] shouldBe 7.days.inWholeMilliseconds
    }

    @Test
    fun `an airing standalone title is asked again after three days, a finished one is not`() = runTest {
        val airingApi = FakeGraphApi.standalone(finished = false)
        val airing = orchestrator(airingApi)
        airing.run(request(null, now = 0, query = movieQuery))
        val airingCalls = airingApi.calls
        airing.run(request(null, now = 2.days.inWholeMilliseconds, query = movieQuery))
        airingApi.calls shouldBe airingCalls
        airing.run(request(null, now = 4.days.inWholeMilliseconds, query = movieQuery))
        (airingApi.calls > airingCalls) shouldBe true

        val finishedApi = FakeGraphApi.standalone(finished = true)
        val finished = orchestrator(finishedApi)
        finished.run(request(null, now = 0, query = movieQuery))
        val finishedCalls = finishedApi.calls
        finished.run(request(null, now = 20.days.inWholeMilliseconds, query = movieQuery))
        finishedApi.calls shouldBe finishedCalls
    }

    // --- the four tiers side by side ---

    private fun tiered(
        extension: suspend () -> List<String> = { listOf("ext") },
        keyword: (suspend () -> List<String>)? = { listOf("kw") },
        genre: (suspend () -> List<String>)? = { listOf("genre") },
    ) = RelatedTitlesOrchestrator.Request(
        query = query.copy(trackerIds = mapOf("fake" to "1")),
        now = 0,
        extensionHasOrder = false,
        extensionRecommendations = extension,
        keywordSearch = keyword,
        genreSearch = genre,
    )

    @Test
    fun `all four tiers answer and none stops another`() = runTest {
        val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))

        val result = orchestrator(api).run(tiered())

        result.extensionRecommendations shouldBe listOf("ext")
        result.keywordRecommendations shouldBe listOf("kw")
        result.genreRecommendations shouldBe listOf("genre")
        result.titles.recommendations.map { it.externalId } shouldBe listOf("r1")
    }

    @Test
    fun `a tier that throws gives nothing and the others still answer`() = runTest {
        val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))

        val result = orchestrator(api).run(
            tiered(extension = { error("site down") }, genre = { error("no filter") }),
        )

        result.extensionRecommendations shouldBe emptyList()
        result.genreRecommendations shouldBe emptyList()
        result.keywordRecommendations shouldBe listOf("kw")
        result.titles.recommendations.map { it.externalId } shouldBe listOf("r1")
    }

    @Test
    fun `AniList failing does not take the source tiers with it`() = runTest {
        val api = FakeGraphApi.franchise(3).also { it.failing = true }

        val result = orchestrator(api).run(tiered())

        result.titles.recommendations shouldBe emptyList()
        result.extensionRecommendations shouldBe listOf("ext")
        result.keywordRecommendations shouldBe listOf("kw")
        result.genreRecommendations shouldBe listOf("genre")
    }

    @Test
    fun `a missing genre tier is skipped and recommendations turned off run nothing`() = runTest {
        val api = FakeGraphApi.franchise(3)
        orchestrator(api).run(tiered(genre = null)).genreRecommendations shouldBe emptyList()

        var calls = 0
        val off = RelatedWant(order = true, recommendations = false)
        val result = orchestrator(api).run(
            RelatedTitlesOrchestrator.Request(
                query = query.copy(trackerIds = mapOf("fake" to "1")),
                now = 0,
                sections = off,
                extensionHasOrder = false,
                extensionRecommendations = { calls++; listOf("x") },
                keywordSearch = { calls++; listOf("x") },
                genreSearch = { calls++; listOf("x") },
            ),
        )

        calls shouldBe 0
        result.genreRecommendations shouldBe emptyList()
    }
}
