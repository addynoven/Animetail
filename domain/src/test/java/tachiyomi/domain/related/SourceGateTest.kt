package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.service.SourceGate
import tachiyomi.domain.related.service.SourceSuggestionsCache

class SourceGateTest {

    private class RateLimited : Exception("429")

    private fun TestScope.gate(
        maxConcurrent: Int = 2,
        staggerMs: Long = 100,
        cooldownMs: Long = 5_000,
    ) = SourceGate(
        maxConcurrent = maxConcurrent,
        staggerMs = staggerMs,
        cooldownMs = cooldownMs,
        isRateLimit = { it is RateLimited },
        now = { currentTime },
    )

    @Test
    fun `a source never has more than two requests at once`() = runTest {
        val gate = gate(staggerMs = 0)
        var running = 0
        var peak = 0

        (1..6).map {
            async {
                gate.run(1L) {
                    running++
                    peak = maxOf(peak, running)
                    delay(1_000)
                    running--
                }
            }
        }.awaitAll()

        peak shouldBe 2
    }

    @Test
    fun `another source is not held back by a busy one`() = runTest {
        val gate = gate(maxConcurrent = 1, staggerMs = 0)
        val startedAt = mutableMapOf<Long, Long>()

        listOf(1L, 1L, 2L).map { source ->
            async {
                gate.run(source) {
                    startedAt.putIfAbsent(source * 10 + startedAt.size, currentTime)
                    delay(1_000)
                }
            }
        }.awaitAll()

        // Source 2 started at once although source 1 had a request waiting.
        (startedAt.values.count { it == 0L }) shouldBe 2
    }

    @Test
    fun `requests to one source start at least the stagger apart`() = runTest {
        val gate = gate(maxConcurrent = 5, staggerMs = 300)
        val starts = mutableListOf<Long>()

        (1..4).map { async { gate.run(1L) { starts += currentTime } } }.awaitAll()

        starts.sorted() shouldBe listOf(0L, 300L, 600L, 900L)
    }

    @Test
    fun `a 429 cools the source down and the rest of its requests do not go out`() = runTest {
        val gate = gate(maxConcurrent = 1, staggerMs = 0)
        var sent = 0

        val results = (1..4).map {
            async {
                runCatching {
                    gate.run(1L) {
                        sent++
                        throw RateLimited()
                    }
                }.exceptionOrNull()
            }
        }.awaitAll()

        sent shouldBe 1
        (results[0] is RateLimited) shouldBe true
        results.drop(1).all { it is SourceGate.CoolingDown } shouldBe true
        gate.isCoolingDown(1L) shouldBe true
    }

    @Test
    fun `the cooldown ends and only that source was cooling`() = runTest {
        val gate = gate(staggerMs = 0, cooldownMs = 5_000)
        runCatching { gate.run(1L) { throw RateLimited() } }

        gate.isCoolingDown(1L) shouldBe true
        gate.isCoolingDown(2L) shouldBe false
        gate.run(2L) { "ok" } shouldBe "ok"

        delay(5_001)
        gate.isCoolingDown(1L) shouldBe false
        gate.run(1L) { "back" } shouldBe "back"
    }

    @Test
    fun `an ordinary failure does not cool the source down and is not retried`() = runTest {
        val gate = gate(staggerMs = 0)
        var sent = 0

        runCatching { gate.run(1L) { sent++; error("timeout") } }

        sent shouldBe 1
        gate.isCoolingDown(1L) shouldBe false
    }

    @Test
    fun `the suggestions cache keeps an answer until its time is up and drops the oldest`() = runTest {
        val cache = SourceSuggestionsCache<String>(maxEntries = 2, now = { currentTime })

        cache.put(1L, "one", ttlMs = 1_000)
        cache.get(1L) shouldBe "one"
        delay(1_001)
        cache.get(1L) shouldBe null

        cache.put(1L, "a", 10_000)
        cache.put(2L, "b", 10_000)
        cache.put(3L, "c", 10_000)
        cache.get(1L) shouldBe null
        cache.get(3L) shouldBe "c"
    }
}
