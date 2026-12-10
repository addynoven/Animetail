package tachiyomi.domain.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.related.TitleMatcher
import kotlin.time.Duration.Companion.hours

/** A title found in an extension's own search, enough to make the app's entry for it. */
data class ResolveHit(val title: String, val url: String, val thumbnailUrl: String?)

/**
 * One extension to try, in order.
 * @property search throws when the extension errors
 * @property hasChapters whether the hit has at least one readable chapter in this extension; a title without
 * chapters is as good as not there. Throws when the extension errors.
 * @property direct a hit known without searching (MangaDex by id); it is still checked with [hasChapters]
 */
class ResolveCandidate(
    val id: String,
    val search: suspend (String) -> List<ResolveHit>,
    val hasChapters: suspend (ResolveHit) -> Boolean = { true },
    val direct: ResolveHit? = null,
)

data class ResolvedTitle(val candidateId: String, val hit: ResolveHit)

/** Remembers which extension entry a title resolved to, and which ones had nothing for it. */
interface ResolveStore {
    suspend fun get(normalizedTitle: String): ResolvedTitle?
    suspend fun put(normalizedTitle: String, resolved: ResolvedTitle)
    suspend fun remove(normalizedTitle: String)

    /** The extension had no chapters (or failed) for this title at [now]; skipped until the negative ttl passes. */
    suspend fun markDead(normalizedTitle: String, candidateId: String, now: Long)
    suspend fun deadSince(normalizedTitle: String, candidateId: String): Long?
    suspend fun clearDead(normalizedTitle: String)
}

/**
 * Finds the extension entry a tapped title can really be read from. Order: the remembered mapping (checked
 * again), then each candidate in order: a direct hit or a strict title match ([TitleMatcher]), and the hit must
 * have chapters. A candidate that errors, has no match, or has zero chapters is skipped for this title and
 * remembered as dead for [deadTtlMillis] (so it is not retried on every tap, only later). [report] tells the
 * caller how each extension answered a search (for the dead-source logic, zero chapters is not a source
 * failure); [onSkipped] fires when a candidate was passed over, to show "looking for another source".
 * Returns null only when every candidate failed.
 */
class TitleResolver(
    private val store: ResolveStore,
    private val timeoutMillis: Long = 20_000L,
    private val deadTtlMillis: Long = DEAD_TTL_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val report: (candidateId: String, ok: Boolean) -> Unit = { _, _ -> },
    private val onSkipped: (candidateId: String) -> Unit = {},
) {
    suspend fun resolve(title: String, candidates: List<ResolveCandidate>): ResolvedTitle? {
        val key = TitleMatcher.normalize(title)
        if (key.isEmpty()) return null

        val remembered = store.get(key)
        if (remembered != null) {
            val candidate = candidates.firstOrNull { it.id == remembered.candidateId }
            if (candidate != null && !isDead(key, candidate.id)) {
                if (check(candidate, remembered.hit, key, title)) {
                    logcat(LogPriority.INFO, tag = TAG) { "'$title' remembered as ${candidate.id}" }
                    return remembered
                }
            }
            store.remove(key)
        }

        for (candidate in candidates) {
            if (isDead(key, candidate.id)) {
                logcat(LogPriority.INFO, tag = TAG) { "${candidate.id} skipped for '$title', it had nothing recently" }
                continue
            }
            try {
                val hit = candidate.direct ?: run {
                    val hits = withTimeout(timeoutMillis) { candidate.search(title) }
                    report(candidate.id, true)
                    TitleMatcher.bestMatch(listOf(title), hits.map { TitleMatcher.Candidate(it, listOf(it.title)) })
                }
                if (hit == null) {
                    logcat(LogPriority.INFO, tag = TAG) { "'$title' has no match in ${candidate.id}" }
                    store.markDead(key, candidate.id, clock())
                    onSkipped(candidate.id)
                    continue
                }
                if (check(candidate, hit, key, title)) {
                    val resolved = ResolvedTitle(candidate.id, hit)
                    store.put(key, resolved)
                    logcat(LogPriority.INFO, tag = TAG) { "'$title' resolved by ${candidate.id}" }
                    return resolved
                }
                onSkipped(candidate.id)
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                report(candidate.id, false)
                store.markDead(key, candidate.id, clock())
                onSkipped(candidate.id)
                logcat(LogPriority.WARN, tag = TAG) { "${candidate.id} failed for '$title': $e" }
            }
        }
        return null
    }

    /** True when the hit has chapters. Zero chapters or an error marks the candidate dead for this title. */
    private suspend fun check(candidate: ResolveCandidate, hit: ResolveHit, key: String, title: String): Boolean {
        val ok = try {
            withTimeout(timeoutMillis) { candidate.hasChapters(hit) }
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            logcat(LogPriority.WARN, tag = TAG) { "${candidate.id} chapter check failed for '$title': $e" }
            false
        }
        if (!ok) {
            logcat(LogPriority.INFO, tag = TAG) { "${candidate.id} has no readable chapters for '$title'" }
            store.markDead(key, candidate.id, clock())
        }
        return ok
    }

    private suspend fun isDead(key: String, candidateId: String): Boolean {
        val since = store.deadSince(key, candidateId) ?: return false
        return clock() - since < deadTtlMillis
    }

    /** Forget the mapping and the dead marks of a title, so an explicit retry looks everywhere again. */
    suspend fun forget(title: String) {
        val key = TitleMatcher.normalize(title)
        store.remove(key)
        store.clearDead(key)
    }

    companion object {
        const val TAG = "TitleResolver"
        val DEAD_TTL_MILLIS = 4.hours.inWholeMilliseconds
    }
}
