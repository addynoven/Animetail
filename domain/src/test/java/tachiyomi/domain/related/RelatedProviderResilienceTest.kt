package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedFamily
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.service.GraphCandidate
import tachiyomi.domain.related.service.GraphNode
import tachiyomi.domain.related.service.GraphRelatedProvider
import tachiyomi.domain.related.service.ProviderCircuitBreaker
import tachiyomi.domain.related.service.RelatedProvider
import tachiyomi.domain.related.service.RelatedProviderChain
import tachiyomi.domain.related.service.RelatedTitlesOrchestrator
import kotlin.time.Duration.Companion.minutes

/** The hardened chain: a dead provider falls through to the next, is skipped for a while, and the keyword search is last. */
class RelatedProviderResilienceTest {

    private fun media(id: String, kind: RelatedKind, format: String = "TV") =
        RelatedMedia("p", id, "T$id", format = format, kind = kind)

    private val order = RelatedTitles(
        chain = listOf(media("1", RelatedKind.CURRENT), media("2", RelatedKind.SEQUEL)),
    )
    private val recs = RelatedTitles(recommendations = listOf(media("9", RelatedKind.RECOMMENDATION)))
    private val query = RelatedQuery(1, RelatedEntryType.ANIME, "Show 1")

    private class Fake(
        override val id: String,
        var answer: RelatedTitles = RelatedTitles.EMPTY,
        var fails: Boolean = false,
        var hangs: Boolean = false,
        private val resolved: String? = "x",
    ) : RelatedProvider {
        var resolves = 0
        var fetches = 0
        var lastId: String? = null

        override suspend fun resolve(query: RelatedQuery): String? {
            resolves++
            return resolved
        }

        override suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant): RelatedTitles {
            fetches++
            lastId = externalId
            if (hangs) awaitCancellation()
            if (fails) error("$id is down")
            return answer
        }
    }

    private class Keyword {
        var calls = 0
        val search: suspend () -> List<String> = {
            calls++
            listOf("keyword hit")
        }
    }

    private fun request(keyword: Keyword, now: Long = 0, forceRefresh: Boolean = false, query: RelatedQuery = this.query) =
        RelatedTitlesOrchestrator.Request(
            query = query,
            now = now,
            forceRefresh = forceRefresh,
            extensionHasOrder = false,
            extensionRecommendations = { emptyList<String>() },
            keywordSearch = keyword.search,
        )

    // --- falling through ---

    @Test
    fun `AniList throws and Jikan answers, the keyword search is not called`() = runTest {
        val anilist = Fake("anilist", fails = true)
        val jikan = Fake("jikan", answer = RelatedTitles(chain = order.chain, recommendations = recs.recommendations))
        val store = MemoryTitlesStore()
        val keyword = Keyword()

        val result = RelatedTitlesOrchestrator<String>(listOf(anilist, jikan), store).run(request(keyword))

        result.titles.chain.map { it.externalId } shouldBe listOf("1", "2")
        result.titles.recommendations.size shouldBe 1
        anilist.fetches shouldBe 1
        jikan.fetches shouldBe 1
        keyword.calls shouldBe 0
        store.writes shouldBe 1
    }

    @Test
    fun `every provider fails, the keyword search runs exactly once and nothing is cached`() = runTest {
        val providers = listOf(Fake("anilist", fails = true), Fake("jikan", fails = true), Fake("kitsu", fails = true))
        val store = MemoryTitlesStore()
        val keyword = Keyword()

        val result = RelatedTitlesOrchestrator<String>(providers, store).run(request(keyword))

        keyword.calls shouldBe 1
        result.keywordRecommendations shouldBe listOf("keyword hit")
        store.writes shouldBe 0
    }

    @Test
    fun `when every provider fails the old cached answer is kept and the keyword search stays out`() = runTest {
        val store = MemoryTitlesStore()
        store.titles[1] = RelatedTitles(chain = order.chain, recommendations = recs.recommendations)
        store.expiresAt[1] = 10
        val keyword = Keyword()

        val result = RelatedTitlesOrchestrator<String>(listOf(Fake("anilist", fails = true)), store)
            .run(request(keyword, now = 1000))

        result.titles.recommendations.size shouldBe 1
        keyword.calls shouldBe 0
        store.writes shouldBe 0
    }

    @Test
    fun `a provider that hangs counts as failed and the next one answers`() = runTest {
        val slow = Fake("anilist", hangs = true)
        val next = Fake("jikan", answer = order)
        val chain = RelatedProviderChain(listOf(slow, next), MemoryTitlesStore(), providerTimeoutMillis = 1_000)

        val result = chain.fetch(query, now = 0)

        result?.chain?.size shouldBe 2
        next.fetches shouldBe 1
    }

    // --- only asking for what is still empty ---

    @Test
    fun `a provider that returns nothing does not stop the chain`() = runTest {
        val empty = Fake("anilist")
        val next = Fake("jikan", answer = order)
        val chain = RelatedProviderChain(listOf(empty, next), MemoryTitlesStore())

        val result = chain.fetch(query, now = 0, want = RelatedWant(order = true, recommendations = false))

        result?.chain?.size shouldBe 2
        empty.fetches shouldBe 1
        next.fetches shouldBe 1
    }

    @Test
    fun `the next provider is not asked when the section is already filled`() = runTest {
        val first = Fake("anilist", answer = RelatedTitles(chain = order.chain, recommendations = recs.recommendations))
        val next = Fake("jikan", answer = order)
        val chain = RelatedProviderChain(listOf(first, next), MemoryTitlesStore())

        chain.fetch(query, now = 0)

        next.fetches shouldBe 0
        next.resolves shouldBe 0
    }

    @Test
    fun `the next provider is asked for the section that is still empty`() = runTest {
        val first = Fake("anilist", answer = order)
        val next = Fake("jikan", answer = recs)
        val chain = RelatedProviderChain(listOf(first, next), MemoryTitlesStore())

        val result = chain.fetch(query, now = 0)

        result?.chain?.size shouldBe 2
        result?.recommendations?.size shouldBe 1
    }

    // --- ids ---

    @Test
    fun `a tracker id is used instead of a search`() = runTest {
        val jikan = Fake("jikan", answer = order)
        val tracked = query.copy(trackerIds = mapOf("jikan" to "16498"))

        RelatedProviderChain(listOf(jikan), MemoryTitlesStore()).fetch(tracked, now = 0)

        jikan.resolves shouldBe 0
        jikan.lastId shouldBe "16498"
    }

    @Test
    fun `without a tracker id the search runs once and its answer, also no match, is remembered`() = runTest {
        val jikan = Fake("jikan", answer = order)
        val none = Fake("kitsu", resolved = null)
        val store = MemoryTitlesStore()
        val chain = RelatedProviderChain(listOf(none, jikan), store)

        chain.fetch(query, now = 0)
        chain.fetch(query, now = 1000)

        none.resolves shouldBe 1
        jikan.resolves shouldBe 1
        store.ids[1L to "kitsu"]?.externalId shouldBe null
    }

    // --- the circuit breaker ---

    @Test
    fun `the breaker opens after three failures in a row and closes after the cooldown`() = runTest {
        var clock = 0L
        val breaker = ProviderCircuitBreaker(failureThreshold = 3, cooldownMillis = 10.minutes.inWholeMilliseconds) { clock }

        repeat(2) { breaker.recordFailure("a") }
        breaker.isOpen("a") shouldBe false
        breaker.recordFailure("a")
        breaker.isOpen("a") shouldBe true
        breaker.isOpen("b") shouldBe false

        clock = 9.minutes.inWholeMilliseconds
        breaker.isOpen("a") shouldBe true
        clock = 10.minutes.inWholeMilliseconds
        breaker.isOpen("a") shouldBe false
    }

    @Test
    fun `a success resets the count, a failed trial after the cooldown opens it again at once`() {
        var clock = 0L
        val breaker = ProviderCircuitBreaker(3, 1000) { clock }

        repeat(2) { breaker.recordFailure("a") }
        breaker.recordSuccess("a")
        breaker.recordFailure("a")
        breaker.isOpen("a") shouldBe false

        repeat(2) { breaker.recordFailure("a") }
        breaker.isOpen("a") shouldBe true
        clock = 1500
        breaker.isOpen("a") shouldBe false
        breaker.recordFailure("a")
        breaker.isOpen("a") shouldBe true
    }

    @Test
    fun `the chain skips a provider whose breaker is open and tries it again after the cooldown`() = runTest {
        var clock = 0L
        val breaker = ProviderCircuitBreaker(3, 10.minutes.inWholeMilliseconds) { clock }
        val dead = Fake("anilist", fails = true)
        val alive = Fake("jikan", answer = order)
        val chain = RelatedProviderChain(listOf(dead, alive), MemoryTitlesStore(), breaker)

        repeat(3) { chain.fetch(query.copy(entryId = it + 1L), now = 0) }
        dead.fetches shouldBe 3

        // Open: the next entries do not wait on the dead provider at all.
        repeat(2) { chain.fetch(query.copy(entryId = 10L + it), now = 0) }
        dead.fetches shouldBe 3
        alive.fetches shouldBe 5

        clock = 11.minutes.inWholeMilliseconds
        dead.fails = false
        dead.answer = order
        chain.fetch(query.copy(entryId = 99), now = 0)
        dead.fetches shouldBe 4
        breaker.isOpen("anilist") shouldBe false
    }

    @Test
    fun `when the breaker skips every provider the chain returns null so the old answer is kept`() = runTest {
        val breaker = ProviderCircuitBreaker(1, 1000) { 0 }
        breaker.recordFailure("anilist")
        val provider = Fake("anilist", answer = order)

        RelatedProviderChain(listOf(provider), MemoryTitlesStore(), breaker).fetch(query, now = 0) shouldBe null
        provider.fetches shouldBe 0
    }

    // --- adaptations ---

    @Test
    fun `the adaptation kind follows the media types`() {
        val a = RelatedEntryType.ANIME
        val m = RelatedEntryType.MANGA
        val n = RelatedEntryType.NOVEL
        RelatedFamily.adaptationKind(a, m) shouldBe RelatedKind.SOURCE
        RelatedFamily.adaptationKind(a, n) shouldBe RelatedKind.SOURCE
        RelatedFamily.adaptationKind(a, a) shouldBe null
        RelatedFamily.adaptationKind(m, a) shouldBe RelatedKind.ADAPTATION
        RelatedFamily.adaptationKind(m, n) shouldBe RelatedKind.SOURCE
        RelatedFamily.adaptationKind(m, m) shouldBe null
        RelatedFamily.adaptationKind(n, a) shouldBe RelatedKind.ADAPTATION
        RelatedFamily.adaptationKind(n, m) shouldBe RelatedKind.ADAPTATION
        RelatedFamily.adaptationKind(n, n) shouldBe null
    }

    @Test
    fun `a work with only adaptations has no chain but still shows the order section`() = runTest {
        val anime = media("20", RelatedKind.ADAPTATION)
        val novel = media("5", RelatedKind.CURRENT, format = "NOVEL")
        val api = FakeGraphApi(
            nodes = mapOf("5" to GraphNode(novel, emptyList(), adaptations = listOf(anime), finished = true)),
            searchResult = listOf(GraphCandidate("5", listOf("Light Novel"))),
        )
        val provider = GraphRelatedProvider("fake", api, allowAdult = { false })

        val titles = provider.fetch("5", RelatedQuery(1, RelatedEntryType.NOVEL, "Light Novel"), RelatedWant.ALL)

        titles.chain shouldBe emptyList()
        titles.hasOrder shouldBe false
        titles.adaptations.map { it.externalId } shouldBe listOf("20")
        titles.showsOrderSection shouldBe true
        titles.isEmpty shouldBe false
        RelatedCachePolicy.ttlMillis(titles) shouldBe RelatedCachePolicy.DEFAULT_TTL
    }

    @Test
    fun `adaptations are kept from the first provider that has them while the order may come from another`() = runTest {
        val adaptation = media("20", RelatedKind.ADAPTATION)
        val first = Fake("anilist", answer = RelatedTitles(adaptations = listOf(adaptation)))
        val second = Fake("kitsu", answer = order)

        val result = RelatedProviderChain(listOf(first, second), MemoryTitlesStore())
            .fetch(query, now = 0, want = RelatedWant(order = true, recommendations = false))

        result?.adaptations?.map { it.externalId } shouldBe listOf("20")
        result?.chain?.size shouldBe 2
    }

    @Test
    fun `the root card falls back to the entry's own title and cover when the provider has none`() = runTest {
        val bare = RelatedMedia("fake", "1", title = "", kind = RelatedKind.CURRENT)
        val next = media("2", RelatedKind.SEQUEL)
        val api = FakeGraphApi(
            mapOf(
                "1" to GraphNode(bare, listOf(RelationEdge(RelatedKind.SEQUEL, next))),
                "2" to GraphNode(next, emptyList()),
            ),
        )
        val provider = GraphRelatedProvider("fake", api, allowAdult = { false })

        val titles = provider.fetch("1", query.copy(coverUrl = "http://cover"), RelatedWant(true, false))

        val current = titles.chain.first { it.kind == RelatedKind.CURRENT }
        current.title shouldBe "Show 1"
        current.coverUrl shouldBe "http://cover"
    }
}
