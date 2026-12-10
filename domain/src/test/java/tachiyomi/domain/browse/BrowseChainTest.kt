package tachiyomi.domain.browse

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.service.ProviderCircuitBreaker

class BrowseChainTest {

    private class MemoryCache : BrowseCache {
        val map = mutableMapOf<String, CachedEntry>()
        override suspend fun get(key: String) = map[key]
        override suspend fun put(key: String, json: String, storedAt: Long) {
            map[key] = CachedEntry(json, storedAt)
        }
    }

    private class Fake(override val id: String, var fails: Boolean = false, var empty: Boolean = false) : BrowseProvider {
        var calls = 0
        private fun rows() = if (empty) emptyList() else listOf(
            BrowseRow("r", "Row", listOf(BrowseTitle("$id:1", "T", "u", origin = id))),
        )
        override suspend fun homeRows(): List<BrowseRow> {
            calls++
            if (fails) error("down")
            return rows()
        }
        override suspend fun search(query: String, page: Int): BrowsePage {
            calls++
            if (fails) error("down")
            return BrowsePage(rows().flatMap { it.titles }, false)
        }
    }

    private var now = 0L
    private fun chain(vararg p: BrowseProvider, cache: MemoryCache = MemoryCache(), breaker: ProviderCircuitBreaker? = null) =
        BrowseChain(p.toList(), cache, breaker, clock = { now })

    @Test
    fun `first provider answers and the second is not asked`() = runTest {
        val a = Fake("mangadex"); val b = Fake("anilist")
        val r = chain(a, b).home().toList()
        r.single().origin shouldBe "mangadex"
        b.calls shouldBe 0
    }

    @Test
    fun `falls to the next provider when the first fails or is empty`() = runTest {
        chain(Fake("mangadex", fails = true), Fake("anilist")).home().toList().single().origin shouldBe "anilist"
        chain(Fake("mangadex", empty = true), Fake("anilist")).home().toList().single().origin shouldBe "anilist"
    }

    @Test
    fun `fresh cache is returned without any request`() = runTest {
        val a = Fake("mangadex")
        val c = chain(a)
        c.home().toList()
        a.calls shouldBe 1
        now += 1_000
        val r = c.home().toList().single()
        r.origin shouldBe "cache"; r.stale shouldBe false
        a.calls shouldBe 1
    }

    @Test
    fun `stale cache is returned first then refreshed`() = runTest {
        val a = Fake("mangadex")
        val c = chain(a)
        c.home().toList()
        now += BrowseChain.HOME_TTL_MILLIS + 1
        val r = c.home().toList()
        r.size shouldBe 2
        r[0].origin shouldBe "cache"; r[0].stale shouldBe true
        r[1].origin shouldBe "mangadex"
    }

    @Test
    fun `all providers failing returns the saved rows as offline`() = runTest {
        val a = Fake("mangadex")
        val c = chain(a)
        c.home().toList()
        now += BrowseChain.HOME_TTL_MILLIS + 1
        a.fails = true
        val r = c.home().toList().last()
        r.offline shouldBe true; r.origin shouldBe "cache"
    }

    @Test
    fun `nothing saved and everything failing throws`() = runTest {
        var thrown = false
        try { chain(Fake("mangadex", fails = true)).home().toList() } catch (_: BrowseUnavailableException) { thrown = true }
        thrown shouldBe true
    }

    @Test
    fun `an open circuit skips the provider`() = runTest {
        val breaker = ProviderCircuitBreaker(failureThreshold = 1, cooldownMillis = 1000, clock = { now })
        val a = Fake("mangadex", fails = true); val b = Fake("anilist")
        val c = chain(a, b, breaker = breaker)
        c.search("x", 1).toList()
        c.search("y", 1).toList()
        a.calls shouldBe 1
    }
}
