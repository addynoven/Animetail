package tachiyomi.domain.browse

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class SourceBrowseTest {

    private class MemoryCache : BrowseCache {
        val map = mutableMapOf<String, CachedEntry>()
        override suspend fun get(key: String) = map[key]
        override suspend fun put(key: String, json: String, storedAt: Long) { map[key] = CachedEntry(json, storedAt) }
    }

    private class FakeSource(
        override val id: String,
        var fails: Boolean = false,
        var empty: Boolean = false,
        var hasSeasonal: Boolean = true,
    ) : BrowseSource {
        var popularCalls = 0
        var seasonalCalls = 0
        private fun page() = BrowsePage(if (empty) emptyList() else listOf(BrowseTitle("$id:/a", "A", "", id, "/a")), false)
        override suspend fun popular(page: Int): BrowsePage { popularCalls++; if (fails) error("down"); return page() }
        override suspend fun latest(): BrowsePage? = if (fails) error("down") else page()
        override suspend fun seasonal(): BrowsePage? { seasonalCalls++; return if (hasSeasonal) page() else null }
        override suspend fun search(query: String, page: Int): BrowsePage { if (fails) error("down"); return page() }
    }

    private var now = 0L
    private val cache = MemoryCache()
    private fun browse(vararg s: BrowseSource) = SourceBrowse({ s.toList() }, cache, clock = { now })

    @Test
    fun `the first source in order is the active one`() = runTest {
        val a = FakeSource("mangafire")
        val b = FakeSource("mangakakalot")
        browse(a, b).home().sourceId shouldBe "mangafire"
        b.popularCalls shouldBe 0
    }

    @Test
    fun `home switches as a whole to the next source when the first fails`() = runTest {
        val a = FakeSource("mangafire", fails = true)
        val b = FakeSource("mangakakalot")
        val home = browse(a, b).home()
        home.sourceId shouldBe "mangakakalot"
        home.rows.flatMap { it.titles }.all { it.sourceKey == "mangakakalot" } shouldBe true
    }

    @Test
    fun `an empty popular list counts as a failure`() = runTest {
        browse(FakeSource("a", empty = true), FakeSource("b")).home().sourceId shouldBe "b"
    }

    @Test
    fun `all sources failing throws`() = runTest {
        val br = browse(FakeSource("a", fails = true), FakeSource("b", fails = true))
        (runCatching { br.home() }.exceptionOrNull() is BrowseUnavailableException) shouldBe true
    }

    @Test
    fun `a failed source is tried last until the failure memory passes`() = runTest {
        val a = FakeSource("a", fails = true)
        val b = FakeSource("b")
        val br = browse(a, b)
        br.home()
        a.fails = false
        now += 1_000
        br.search("x", 1).sourceId shouldBe "b"
        now += SourceBrowse.FAILURE_MILLIS
        br.search("x", 1).sourceId shouldBe "a"
    }

    @Test
    fun `retry forgets failures`() = runTest {
        val a = FakeSource("a", fails = true)
        val b = FakeSource("b")
        val br = browse(a, b)
        br.home()
        a.fails = false
        br.retry()
        br.search("x", 1).sourceId shouldBe "a"
    }

    @Test
    fun `search pinned to a source does not switch`() = runTest {
        val br = browse(FakeSource("a", fails = true), FakeSource("b"))
        (runCatching { br.search("x", 2, only = "a") }.exceptionOrNull() is BrowseUnavailableException) shouldBe true
    }

    @Test
    fun `rows are cached for 6 hours and seasonal for 7 days`() = runTest {
        val a = FakeSource("a")
        val br = browse(a)
        br.home()
        now += 5 * 60 * 60 * 1000L
        br.home()
        a.popularCalls shouldBe 1
        now += 2 * 60 * 60 * 1000L
        br.home()
        a.popularCalls shouldBe 2
        a.seasonalCalls shouldBe 1
        now += SourceBrowse.SEASONAL_TTL_MILLIS
        br.home()
        a.seasonalCalls shouldBe 2
    }

    @Test
    fun `a source without a seasonal list just has no seasonal row`() = runTest {
        browse(FakeSource("a", hasSeasonal = false)).home().rows.map { it.key } shouldBe listOf("popular", "latest")
    }
}
