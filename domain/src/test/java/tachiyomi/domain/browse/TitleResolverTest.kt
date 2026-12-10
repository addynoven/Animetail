package tachiyomi.domain.browse

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class TitleResolverTest {

    private class MemoryStore : ResolveStore {
        val map = mutableMapOf<String, ResolvedTitle>()
        val dead = mutableMapOf<Pair<String, String>, Long>()
        override suspend fun get(normalizedTitle: String) = map[normalizedTitle]
        override suspend fun put(normalizedTitle: String, resolved: ResolvedTitle) { map[normalizedTitle] = resolved }
        override suspend fun remove(normalizedTitle: String) { map.remove(normalizedTitle) }
        override suspend fun markDead(normalizedTitle: String, candidateId: String, now: Long) { dead[normalizedTitle to candidateId] = now }
        override suspend fun deadSince(normalizedTitle: String, candidateId: String) = dead[normalizedTitle to candidateId]
        override suspend fun clearDead(normalizedTitle: String) { dead.keys.removeAll { it.first == normalizedTitle } }
    }

    private var now = 0L
    private fun resolver(store: MemoryStore = MemoryStore(), report: (String, Boolean) -> Unit = { _, _ -> }) =
        TitleResolver(store, clock = { now }, report = report)

    private fun hit(t: String) = ResolveHit(t, "/m/$t", null)
    private fun cand(id: String, vararg titles: String, fails: Boolean = false, chapters: Boolean = true) =
        ResolveCandidate(id, { if (fails) error("dead") else titles.map(::hit) }, { chapters })

    @Test
    fun `first extension with a strict match and chapters wins`() = runTest {
        val r = resolver().resolve("One Piece", listOf(cand("a", "Other"), cand("b", "One Piece"), cand("c", "One Piece")))
        r?.candidateId shouldBe "b"
    }

    @Test
    fun `a first source with zero chapters falls through to the next`() = runTest {
        val r = resolver().resolve(
            "The Game Invades the Earth",
            listOf(
                ResolveCandidate("mangadex", { emptyList() }, { false }, direct = hit("The Game Invades the Earth")),
                cand("mangafire", "The Game Invades the Earth", chapters = true),
            ),
        )
        r?.candidateId shouldBe "mangafire"
    }

    @Test
    fun `an erroring extension is skipped and reported`() = runTest {
        val reports = mutableListOf<Pair<String, Boolean>>()
        val r = resolver(report = { id, ok -> reports += id to ok })
            .resolve("One Piece", listOf(cand("a", fails = true), cand("b", "One Piece")))
        r?.candidateId shouldBe "b"
        reports shouldBe listOf("a" to false, "b" to true)
    }

    @Test
    fun `zero chapters is not reported as a source failure`() = runTest {
        val reports = mutableListOf<Pair<String, Boolean>>()
        resolver(report = { id, ok -> reports += id to ok }).resolve("One Piece", listOf(cand("a", "One Piece", chapters = false)))
        reports shouldBe listOf("a" to true)
    }

    @Test
    fun `a close but different title does not match`() = runTest {
        resolver().resolve("Dragon Ball", listOf(cand("a", "Dragon Ball Z"))) shouldBe null
    }

    @Test
    fun `remembered mapping is used without searching but checked again`() = runTest {
        val store = MemoryStore()
        val r = resolver(store)
        r.resolve("One Piece", listOf(cand("a", "One Piece")))
        var searched = false
        var checked = false
        val spy = ResolveCandidate("a", { searched = true; emptyList() }, { checked = true; true })
        r.resolve("One Piece", listOf(spy))?.candidateId shouldBe "a"
        searched shouldBe false
        checked shouldBe true
    }

    @Test
    fun `a remembered mapping that lost its chapters moves on to the next`() = runTest {
        val store = MemoryStore()
        val r = resolver(store)
        r.resolve("One Piece", listOf(cand("a", "One Piece")))
        r.resolve("One Piece", listOf(cand("a", "One Piece", chapters = false), cand("b", "One Piece")))?.candidateId shouldBe "b"
    }

    @Test
    fun `all failing gives null`() = runTest {
        resolver().resolve("X Y", listOf(cand("a", fails = true), cand("b", "Nope"), cand("c", "X Y", chapters = false))) shouldBe null
    }

    @Test
    fun `negative result is skipped until the ttl passes then retried`() = runTest {
        val store = MemoryStore()
        val r = resolver(store)
        var calls = 0
        val flaky = ResolveCandidate("a", { calls++; listOf(hit("One Piece")) }, { false })
        r.resolve("One Piece", listOf(flaky)) shouldBe null
        calls shouldBe 1
        now += 1_000
        r.resolve("One Piece", listOf(flaky)) shouldBe null
        calls shouldBe 1
        now += TitleResolver.DEAD_TTL_MILLIS
        r.resolve("One Piece", listOf(flaky)) shouldBe null
        calls shouldBe 2
    }

    @Test
    fun `forget clears the negative marks for an explicit retry`() = runTest {
        val store = MemoryStore()
        val r = resolver(store)
        var calls = 0
        val c = ResolveCandidate("a", { calls++; listOf(hit("One Piece")) }, { false })
        r.resolve("One Piece", listOf(c))
        r.forget("One Piece")
        r.resolve("One Piece", listOf(c))
        calls shouldBe 2
    }
}
