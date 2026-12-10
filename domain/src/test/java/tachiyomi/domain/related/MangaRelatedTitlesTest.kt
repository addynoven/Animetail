package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedFamily
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.service.GraphCandidate
import tachiyomi.domain.related.service.GraphNode
import tachiyomi.domain.related.service.GraphRelatedProvider
import tachiyomi.domain.related.service.RelatedGraphApi
import tachiyomi.domain.related.service.RelatedTitlesOrchestrator
import kotlin.time.Duration.Companion.days

/**
 * The same orchestrator serves manga and novels. The tiers, the call budget and the cache do not depend on the
 * kind of entry; what differs is the family AniList is asked about (MANGA or NOVEL) and that manga extensions
 * have no typed relations, only the source website's suggestions.
 */
class MangaRelatedTitlesTest {

    private val kinds = listOf(RelatedEntryType.MANGA, RelatedEntryType.NOVEL)

    private fun query(type: RelatedEntryType, title: String = "Show 1", trackerId: String? = null) = RelatedQuery(
        entryId = 7,
        type = type,
        title = title,
        trackerIds = trackerId?.let { mapOf("fake" to it) }.orEmpty(),
    )

    private class Keyword(private val result: List<String> = listOf("keyword hit")) {
        var calls = 0
        val search: suspend () -> List<String> = {
            calls++
            result
        }
    }

    private fun orchestrator(api: RelatedGraphApi, store: MemoryTitlesStore = MemoryTitlesStore()) =
        RelatedTitlesOrchestrator<String>(listOf(GraphRelatedProvider("fake", api, allowAdult = { false })), store)

    /** Manga extensions never have typed relations, so the extension never has an order. */
    private fun request(
        query: RelatedQuery,
        keyword: Keyword?,
        extensionRecommendations: List<String> = emptyList(),
        now: Long = 0,
        forceRefresh: Boolean = false,
    ) = RelatedTitlesOrchestrator.Request(
        query = query,
        now = now,
        forceRefresh = forceRefresh,
        extensionHasOrder = false,
        extensionRecommendations = { extensionRecommendations },
        keywordSearch = keyword?.search,
    )

    // --- fallback ordering ---

    @Test
    fun `source website suggestions come first and AniList is only asked for the order`() = runTest {
        for (type in kinds) {
            val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))
            val keyword = Keyword()

            val result = orchestrator(api).run(
                request(query(type, trackerId = "1"), keyword, extensionRecommendations = listOf("website pick")),
            )

            keyword.calls shouldBe 0
            result.extensionRecommendations shouldBe listOf("website pick")
            // The order still comes from AniList, its recommendations were not asked for.
            result.titles.hasOrder shouldBe true
            result.titles.recommendations shouldBe emptyList()
            api.recommendationFlags.none { it } shouldBe true
        }
    }

    @Test
    fun `AniList recommendations beat the keyword search`() = runTest {
        for (type in kinds) {
            val api = FakeGraphApi.franchise(2, recommendations = listOf(FakeGraphApi.rec("r1")))
            val keyword = Keyword()

            val result = orchestrator(api).run(request(query(type), keyword))

            keyword.calls shouldBe 0
            result.titles.recommendations.map { it.externalId } shouldBe listOf("r1")
        }
    }

    @Test
    fun `the keyword search is the last resort and runs once, for recommendations only`() = runTest {
        for (type in kinds) {
            val api = FakeGraphApi(emptyMap())
            val keyword = Keyword(listOf("a", "b"))

            val result = orchestrator(api).run(request(query(type), keyword))

            keyword.calls shouldBe 1
            result.keywordRecommendations shouldBe listOf("a", "b")
            result.titles.chain shouldBe emptyList()
            result.titles.sideStories shouldBe emptyList()
        }
    }

    @Test
    fun `without AniList the keyword search still runs as the last resort`() = runTest {
        val keyword = Keyword()

        val result = RelatedTitlesOrchestrator<String>(emptyList(), MemoryTitlesStore())
            .run(request(query(RelatedEntryType.NOVEL), keyword))

        keyword.calls shouldBe 1
        result.keywordRecommendations shouldBe listOf("keyword hit")
    }

    // --- call budget and standalone ---

    @Test
    fun `a one shot has no reading order and costs two requests, one with a tracker id`() = runTest {
        for (type in kinds) {
            val api = FakeGraphApi.standalone(recommendations = listOf(FakeGraphApi.rec("r1")))
            val result = orchestrator(api).run(request(query(type, "Lonely Movie"), null))
            api.calls shouldBe 2
            result.titles.hasOrder shouldBe false
            result.titles.recommendations.map { it.externalId } shouldBe listOf("r1")

            val tracked = FakeGraphApi.standalone()
            orchestrator(tracked).run(request(query(type, trackerId = "9"), null))
            tracked.calls shouldBe 1
        }
    }

    @Test
    fun `a series with sequels costs at most four requests however long it is`() = runTest {
        for (type in kinds) {
            val api = FakeGraphApi.franchise(15, recommendations = listOf(FakeGraphApi.rec("r1")))

            val result = orchestrator(api).run(request(query(type), null))

            (api.calls <= 4) shouldBe true
            result.titles.hasOrder shouldBe true
        }
    }

    // --- cache ---

    @Test
    fun `an answer inside its time costs nothing and refresh asks again`() = runTest {
        for (type in kinds) {
            val api = FakeGraphApi.franchise(3, recommendations = listOf(FakeGraphApi.rec("r1")))
            val orchestrator = orchestrator(api)

            orchestrator.run(request(query(type), null, now = 0))
            val afterFirst = api.calls
            orchestrator.run(request(query(type), null, now = 1.days.inWholeMilliseconds))
            api.calls shouldBe afterFirst

            orchestrator.run(request(query(type), null, now = 1.days.inWholeMilliseconds, forceRefresh = true))
            (api.calls > afterFirst) shouldBe true
        }
    }

    @Test
    fun `a finished one shot is kept a month and an ongoing series three days`() = runTest {
        for (type in kinds) {
            val finished = MemoryTitlesStore()
            orchestrator(FakeGraphApi.standalone(finished = true), finished)
                .run(request(query(type, "Lonely Movie"), null, now = 1000))
            finished.expiresAt[7L] shouldBe 1000 + 30.days.inWholeMilliseconds

            val ongoing = MemoryTitlesStore()
            orchestrator(FakeGraphApi.standalone(finished = false), ongoing)
                .run(request(query(type, "Lonely Movie"), null, now = 1000))
            ongoing.expiresAt[7L] shouldBe 1000 + 3.days.inWholeMilliseconds
        }
    }

    // --- NOVEL vs MANGA ---

    private class Entry(val id: String, val type: String, val format: String, val title: String)

    /** An AniList that holds one manga and one light novel with the same title. Each is a one shot. */
    private class FamilyApi(private val entries: List<Entry>) : RelatedGraphApi {

        override suspend fun search(query: RelatedQuery): List<GraphCandidate> = entries
            .filter { RelatedFamily.matches(query.type, it.type, it.format) }
            .map { GraphCandidate(it.id, listOf(it.title)) }

        override suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode> = entries
            .filter { it.id in ids }
            .map {
                GraphNode(
                    media = RelatedMedia("fake", it.id, it.title, format = it.format, kind = RelatedKind.CURRENT),
                    edges = emptyList(),
                    finished = true,
                )
            }
    }

    private val overlord = listOf(
        Entry("1", "MANGA", "MANGA", "Overlord"),
        Entry("2", "MANGA", "NOVEL", "Overlord"),
        Entry("3", "ANIME", "TV", "Overlord"),
    )

    @Test
    fun `a manga is matched with the manga, a novel with the light novel, never the anime`() = runTest {
        val resolved = mutableMapOf<RelatedEntryType, String?>()
        for (type in listOf(RelatedEntryType.MANGA, RelatedEntryType.NOVEL, RelatedEntryType.ANIME)) {
            val api = FamilyApi(overlord)
            resolved[type] = GraphRelatedProvider("fake", api, allowAdult = { false })
                .resolve(query(type, "Overlord"))
        }

        resolved[RelatedEntryType.MANGA] shouldBe "1"
        resolved[RelatedEntryType.NOVEL] shouldBe "2"
        resolved[RelatedEntryType.ANIME] shouldBe "3"
    }

    @Test
    fun `a novel with only a manga on AniList has no match and falls to the keyword search`() = runTest {
        val onlyManga = listOf(Entry("1", "MANGA", "MANGA", "Overlord"))
        val keyword = Keyword()

        val result = orchestrator(FamilyApi(onlyManga))
            .run(request(query(RelatedEntryType.NOVEL, "Overlord"), keyword))

        result.titles.isEmpty shouldBe true
        keyword.calls shouldBe 1
    }

    @Test
    fun `media families follow the AniList type and the NOVEL format`() {
        RelatedFamily.of("ANIME", "TV") shouldBe RelatedEntryType.ANIME
        RelatedFamily.of("MANGA", "MANGA") shouldBe RelatedEntryType.MANGA
        RelatedFamily.of("MANGA", "ONE_SHOT") shouldBe RelatedEntryType.MANGA
        RelatedFamily.of("MANGA", "NOVEL") shouldBe RelatedEntryType.NOVEL
        RelatedFamily.of(null, null) shouldBe RelatedEntryType.MANGA

        RelatedFamily.apiType(RelatedEntryType.ANIME) shouldBe "ANIME"
        RelatedFamily.apiType(RelatedEntryType.MANGA) shouldBe "MANGA"
        // AniList has no NOVEL type, a novel is searched among MANGA and told apart by its format.
        RelatedFamily.apiType(RelatedEntryType.NOVEL) shouldBe "MANGA"
    }
}
