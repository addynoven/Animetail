package tachiyomi.domain.related.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Duration.Companion.minutes

/**
 * Keeps the related-title searches from hammering one website. Every request to a source goes through [run]:
 *
 * - at most [maxConcurrent] at once per source (the rest wait),
 * - each starts at least [staggerMs] after the previous one of that source,
 * - after an answer that means "slow down" (the app's [isRateLimit]: HTTP 429/403, Cloudflare) the source cools down
 *   for [cooldownMs]: its running and queued requests stop and [run] throws [CoolingDown] at once, with no retry.
 *
 * One gate for the whole app, so a source that said no is left alone for every entry that opens. In memory only.
 */
class SourceGate(
    private val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    private val staggerMs: Long = DEFAULT_STAGGER_MS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val isRateLimit: (Throwable) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /** The source said to slow down a moment ago; nothing is sent to it until the cooldown ends. */
    class CoolingDown(val sourceId: Long) : Exception("Source $sourceId is cooling down")

    private class Lane(maxConcurrent: Int) {
        val permits = Semaphore(maxConcurrent)
        val startLock = Mutex()
        var nextStart = 0L
    }

    private val lanes = HashMap<Long, Lane>()
    private val coolingUntil = HashMap<Long, Long>()

    fun isCoolingDown(sourceId: Long): Boolean = synchronized(coolingUntil) {
        val until = coolingUntil[sourceId] ?: return false
        if (now() >= until) {
            coolingUntil.remove(sourceId)
            false
        } else {
            true
        }
    }

    suspend fun <T> run(sourceId: Long, block: suspend () -> T): T {
        if (isCoolingDown(sourceId)) throw CoolingDown(sourceId)
        val lane = synchronized(lanes) { lanes.getOrPut(sourceId) { Lane(maxConcurrent) } }
        return lane.permits.withPermit {
            val wait = lane.startLock.withLock {
                val start = maxOf(now(), lane.nextStart)
                lane.nextStart = start + staggerMs
                start - now()
            }
            if (wait > 0) delay(wait)
            // It may have been told to slow down while this one waited.
            if (isCoolingDown(sourceId)) throw CoolingDown(sourceId)
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (isRateLimit(e)) {
                    synchronized(coolingUntil) { coolingUntil[sourceId] = now() + cooldownMs }
                }
                throw e
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT = 2
        const val DEFAULT_STAGGER_MS = 300L
        val DEFAULT_COOLDOWN_MS = 5.minutes.inWholeMilliseconds
    }
}
