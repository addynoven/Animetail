package tachiyomi.domain.related.resolve

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class RecommendationResolverTest {

    private class MemoryStore : RecommendationResolutionStore {
        val rows = mutableMapOf<Pair<ResolveKind, String>, Pair<ResolvedTarget, Long>>()

        override suspend fun get(kind: ResolveKind, titleKey: String, now: Long): ResolvedTarget? {
            return rows[kind to titleKey]?.takeIf { it.second > now }?.first
        }

        override suspend fun put(kind: ResolveKind, titleKey: String, target: ResolvedTarget, expiresAt: Long) {
            rows[kind to titleKey] = target to expiresAt
        }

        override suspend fun delete(kind: ResolveKind, titleKey: String) {
            rows.remove(kind to titleKey)
        }
    }

    private class FakeSource(
        override val id: Long,
        private val hits: List<SourceHit> = emptyList(),
        private val delayMs: Long = 0,
        private val fails: Boolean = false,
    ) : ResolveSource {
        var searches = 0

        override suspend fun search(query: String): List<SourceHit> {
            searches++
            if (delayMs > 0) delay(delayMs)
            if (fails) error("source down")
            return hits
        }
    }

    private fun hit(title: String, url: String = "/${title.lowercase().replace(' ', '-')}") = SourceHit(title, url)

    private val store = MemoryStore()
    private val resolver = RecommendationResolver(store, now = { 1_000L })

    @Test
    fun `an exact title match opens that entry`() = runTest {
        val source = FakeSource(1, listOf(hit("Berserk Of Gluttony"), hit("Berserk")))

        val result = resolver.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(source))

        val found = result.shouldBeInstanceOf<Resolution.Found>()
        found.target.title shouldBe "Berserk"
        found.target.sourceId shouldBe 1
        found.fromCache shouldBe false
    }

    @Test
    fun `another name of the title matches when the main title does not`() = runTest {
        val source = FakeSource(1, listOf(hit("Shingeki no Kyojin")))

        val result = resolver.resolve(
            ResolveKind.MANGA,
            listOf("Attack on Titan", "Shingeki no Kyojin"),
            listOf(source),
        )

        result.shouldBeInstanceOf<Resolution.Found>().target.title shouldBe "Shingeki no Kyojin"
    }

    @Test
    fun `equally good matches go to the preferred source`() = runTest {
        val preferred = FakeSource(1, listOf(hit("One Piece", "/a")))
        val other = FakeSource(2, listOf(hit("One Piece", "/b")))

        val result = resolver.resolve(ResolveKind.MANGA, listOf("One Piece"), listOf(preferred, other))

        result.shouldBeInstanceOf<Resolution.Found>().target.sourceId shouldBe 1
    }

    @Test
    fun `an exact match in a later source beats a near miss in the preferred one`() = runTest {
        val preferred = FakeSource(1, listOf(hit("One Piece Party")))
        val other = FakeSource(2, listOf(hit("One Piece")))

        val result = resolver.resolve(ResolveKind.MANGA, listOf("One Piece"), listOf(preferred, other))

        result.shouldBeInstanceOf<Resolution.Found>().target.sourceId shouldBe 2
    }

    @Test
    fun `only look-alikes fall back to search`() = runTest {
        // "Dragon Ball Z" is a different work from "Dragon Ball", and a different season is never a match.
        val source = FakeSource(1, listOf(hit("Dragon Ball Z"), hit("Dragon Ball Super"), hit("Dragon Ball 2")))

        val result = resolver.resolve(ResolveKind.MANGA, listOf("Dragon Ball"), listOf(source))

        result shouldBe Resolution.NoMatch
        store.rows.size shouldBe 0
    }

    @Test
    fun `no results and failing sources fall back to search`() = runTest {
        val empty = FakeSource(1)
        val broken = FakeSource(2, fails = true)

        val result = resolver.resolve(ResolveKind.ANIME, listOf("Some Obscure Title"), listOf(empty, broken))

        result shouldBe Resolution.NoMatch
    }

    @Test
    fun `a blank title falls back to search without searching`() = runTest {
        val source = FakeSource(1, listOf(hit("Anything")))

        resolver.resolve(ResolveKind.MANGA, listOf("  ", "!!"), listOf(source)) shouldBe Resolution.NoMatch
        source.searches shouldBe 0
    }

    @Test
    fun `a cached answer skips the network`() = runTest {
        val source = FakeSource(1, listOf(hit("Berserk")))
        resolver.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(source))
        val searchesAfterFirst = source.searches

        val second = resolver.resolve(ResolveKind.MANGA, listOf("berserk!"), listOf(source))

        second.shouldBeInstanceOf<Resolution.Found>().fromCache shouldBe true
        source.searches shouldBe searchesAfterFirst
    }

    @Test
    fun `the cache is kept apart for manga and anime`() = runTest {
        val manga = FakeSource(1, listOf(hit("Berserk", "/manga")))
        val anime = FakeSource(2, listOf(hit("Berserk", "/anime")))
        resolver.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(manga))

        val result = resolver.resolve(ResolveKind.ANIME, listOf("Berserk"), listOf(anime))

        result.shouldBeInstanceOf<Resolution.Found>().target.url shouldBe "/anime"
    }

    @Test
    fun `an expired answer is searched again`() = runTest {
        var clock = 1_000L
        val ttl = 5_000L
        val timed = RecommendationResolver(store, ttlMs = ttl, now = { clock })
        val source = FakeSource(1, listOf(hit("Berserk")))
        timed.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(source))

        clock += ttl + 1
        val result = timed.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(source))

        result.shouldBeInstanceOf<Resolution.Found>().fromCache shouldBe false
        source.searches shouldBe 2
    }

    @Test
    fun `a cached source that is gone is dropped and searched again`() = runTest {
        val gone = FakeSource(1, listOf(hit("Berserk", "/old")))
        resolver.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(gone))
        val replacement = FakeSource(2, listOf(hit("Berserk", "/new")))

        val result = resolver.resolve(
            ResolveKind.MANGA,
            listOf("Berserk"),
            listOf(replacement),
            isUsable = { it.sourceId != 1L },
        )

        result.shouldBeInstanceOf<Resolution.Found>().target.url shouldBe "/new"
    }

    @Test
    fun `a slow source times out and the others still answer`() = runTest {
        val slow = FakeSource(1, listOf(hit("Berserk", "/slow")), delayMs = 60_000)
        val fast = FakeSource(2, listOf(hit("Berserk", "/fast")))
        val quick = RecommendationResolver(store, perSourceTimeoutMs = 1_000, now = { 1_000L })

        val result = quick.resolve(ResolveKind.MANGA, listOf("Berserk"), listOf(slow, fast))

        result.shouldBeInstanceOf<Resolution.Found>().target.url shouldBe "/fast"
    }

    @Test
    fun `only the first sources are searched`() = runTest {
        val sources = (1L..5L).map { FakeSource(it, if (it == 5L) listOf(hit("Berserk")) else emptyList()) }
        val capped = RecommendationResolver(store, maxSources = 3, now = { 1_000L })

        capped.resolve(ResolveKind.MANGA, listOf("Berserk"), sources) shouldBe Resolution.NoMatch
        sources[3].searches shouldBe 0
        sources[4].searches shouldBe 0
    }
}
