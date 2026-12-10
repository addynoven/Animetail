package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.service.RelatedIdStore
import tachiyomi.domain.related.service.RelatedProvider
import tachiyomi.domain.related.service.RelatedProviderChain
import tachiyomi.domain.related.service.ResolvedId
import kotlin.time.Duration.Companion.days

class RelatedProviderChainTest {

    private class MemoryStore : RelatedIdStore {
        val ids = mutableMapOf<Pair<Long, String>, ResolvedId>()
        override suspend fun get(entryId: Long, providerId: String) = ids[entryId to providerId]
        override suspend fun put(entryId: Long, providerId: String, externalId: String?, resolvedAt: Long) {
            ids[entryId to providerId] = ResolvedId(externalId, resolvedAt)
        }
    }

    private class FakeProvider(
        override val id: String,
        private val resolved: String? = "x",
        private val titles: RelatedTitles = RelatedTitles.EMPTY,
        private val fails: Boolean = false,
    ) : RelatedProvider {
        var resolves = 0
        var fetches = 0
        override suspend fun resolve(query: RelatedQuery): String? {
            resolves++
            if (fails) error("down")
            return resolved
        }
        override suspend fun fetch(externalId: String, query: RelatedQuery): RelatedTitles {
            fetches++
            return titles
        }
    }

    private fun media(id: String, kind: RelatedKind) = RelatedMedia("p", id, "T$id", kind = kind)
    private val query = RelatedQuery(1, RelatedEntryType.ANIME, "Title")
    private val order = RelatedTitles(
        chain = listOf(media("1", RelatedKind.CURRENT), media("2", RelatedKind.SEQUEL)),
    )
    private val recs = RelatedTitles(recommendations = listOf(media("9", RelatedKind.RECOMMENDATION)))

    @Test
    fun `the first provider with an order wins and the next fills the recommendations`() = runTest {
        val a = FakeProvider("a", titles = order)
        val b =
            FakeProvider(
                "b",
                titles = RelatedTitles(chain = order.chain.take(1), recommendations = recs.recommendations),
            )
        val result = RelatedProviderChain(listOf(a, b), MemoryStore()).fetch(query, now = 0)!!

        result.chain shouldBe order.chain
        result.recommendations shouldBe recs.recommendations
    }

    @Test
    fun `it stops asking once both sections are filled`() = runTest {
        val a = FakeProvider("a", titles = order.copy(recommendations = recs.recommendations))
        val b = FakeProvider("b", titles = order)
        RelatedProviderChain(listOf(a, b), MemoryStore()).fetch(query, now = 0)

        b.fetches shouldBe 0
    }

    @Test
    fun `a failing provider is skipped`() = runTest {
        val a = FakeProvider("a", fails = true)
        val b = FakeProvider("b", titles = order)

        RelatedProviderChain(listOf(a, b), MemoryStore()).fetch(query, now = 0)!!.chain shouldBe order.chain
    }

    @Test
    fun `when every provider fails the result is null so nothing is cached`() = runTest {
        val store = MemoryStore()
        val result = RelatedProviderChain(listOf(FakeProvider("a", fails = true)), store).fetch(query, now = 0)

        result shouldBe null
        store.ids shouldBe emptyMap()
    }

    @Test
    fun `no match is cached and not retried until it expires`() = runTest {
        val store = MemoryStore()
        val a = FakeProvider("a", resolved = null)
        val chain = RelatedProviderChain(listOf(a), store)

        chain.fetch(query, now = 0)!!.isEmpty shouldBe true
        chain.fetch(query, now = 1.days.inWholeMilliseconds)
        a.resolves shouldBe 1

        chain.fetch(query, now = 31.days.inWholeMilliseconds)
        a.resolves shouldBe 2
    }

    @Test
    fun `a resolved id is reused and a tracker id skips the search`() = runTest {
        val store = MemoryStore()
        val a = FakeProvider("a", titles = order)
        val chain = RelatedProviderChain(listOf(a), store)

        chain.fetch(query, now = 0)
        chain.fetch(query, now = 1)
        a.resolves shouldBe 1

        val b = FakeProvider("b", titles = order)
        RelatedProviderChain(listOf(b), MemoryStore()).fetch(query.copy(trackerIds = mapOf("b" to "42")), now = 0)
        b.resolves shouldBe 0
        b.fetches shouldBe 1
    }
}
