package tachiyomi.domain.browse

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class TitleResolverTest {

    private class MemoryStore : ResolveStore {
        val map = mutableMapOf<String, ResolvedTitle>()
        override suspend fun get(normalizedTitle: String) = map[normalizedTitle]
        override suspend fun put(normalizedTitle: String, resolved: ResolvedTitle) { map[normalizedTitle] = resolved }
        override suspend fun remove(normalizedTitle: String) { map.remove(normalizedTitle) }
    }

    private fun hit(t: String) = ResolveHit(t, "/m/$t", null)
    private fun cand(id: String, vararg titles: String, fails: Boolean = false) =
        ResolveCandidate(id) { if (fails) error("dead") else titles.map(::hit) }

    @Test
    fun `first extension with a strict match wins`() = runTest {
        val r = TitleResolver(MemoryStore()).resolve("One Piece", listOf(cand("a", "Other"), cand("b", "One Piece"), cand("c", "One Piece")))
        r?.candidateId shouldBe "b"
    }

    @Test
    fun `an erroring extension is skipped and reported`() = runTest {
        val reports = mutableListOf<Pair<String, Boolean>>()
        val r = TitleResolver(MemoryStore(), report = { id, ok -> reports += id to ok })
            .resolve("One Piece", listOf(cand("a", fails = true), cand("b", "One Piece")))
        r?.candidateId shouldBe "b"
        reports shouldBe listOf("a" to false, "b" to true)
    }

    @Test
    fun `a close but different title does not match`() = runTest {
        TitleResolver(MemoryStore()).resolve("Dragon Ball", listOf(cand("a", "Dragon Ball Z"))) shouldBe null
    }

    @Test
    fun `remembered mapping is used without searching`() = runTest {
        val store = MemoryStore()
        val resolver = TitleResolver(store)
        resolver.resolve("One Piece", listOf(cand("a", "One Piece")))
        var searched = false
        val spy = ResolveCandidate("a") { searched = true; emptyList() }
        resolver.resolve("One Piece", listOf(spy))?.candidateId shouldBe "a"
        searched shouldBe false
    }

    @Test
    fun `remembered mapping for a missing extension falls back to the next`() = runTest {
        val store = MemoryStore()
        val resolver = TitleResolver(store)
        resolver.resolve("One Piece", listOf(cand("a", "One Piece")))
        resolver.resolve("One Piece", listOf(cand("b", "One Piece")))?.candidateId shouldBe "b"
    }

    @Test
    fun `all failing gives null`() = runTest {
        TitleResolver(MemoryStore()).resolve("X Y", listOf(cand("a", fails = true), cand("b", "Nope"))) shouldBe null
    }
}
