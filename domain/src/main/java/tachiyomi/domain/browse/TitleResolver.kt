package tachiyomi.domain.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.related.TitleMatcher

/** A title found in an extension's own search, enough to make the app's entry for it. */
data class ResolveHit(val title: String, val url: String, val thumbnailUrl: String?)

/** One extension to try, in order. [search] throws when the extension errors. */
class ResolveCandidate(val id: String, val search: suspend (String) -> List<ResolveHit>)

data class ResolvedTitle(val candidateId: String, val hit: ResolveHit)

/** Remembers which extension entry a title resolved to, so the next open skips the search. */
interface ResolveStore {
    suspend fun get(normalizedTitle: String): ResolvedTitle?
    suspend fun put(normalizedTitle: String, resolved: ResolvedTitle)
    suspend fun remove(normalizedTitle: String)
}

/**
 * Finds the extension entry for a title the user tapped. Order: the remembered mapping (if its extension is
 * still among the candidates), then each candidate in order by a strict title match ([TitleMatcher]), moving
 * on when one has no match, errors or times out. [report] tells the caller how each extension answered (for
 * the dead-source logic). Returns null only when every candidate failed or had no match.
 */
class TitleResolver(
    private val store: ResolveStore,
    private val timeoutMillis: Long = 20_000L,
    private val report: (candidateId: String, ok: Boolean) -> Unit = { _, _ -> },
) {
    suspend fun resolve(title: String, candidates: List<ResolveCandidate>): ResolvedTitle? {
        val key = TitleMatcher.normalize(title)
        if (key.isEmpty()) return null

        store.get(key)?.let { remembered ->
            if (candidates.any { it.id == remembered.candidateId }) {
                logcat(LogPriority.INFO, tag = TAG) { "'$title' remembered as ${remembered.candidateId}" }
                return remembered
            }
            store.remove(key)
        }

        for (candidate in candidates) {
            try {
                val hits = withTimeout(timeoutMillis) { candidate.search(title) }
                report(candidate.id, true)
                val match = TitleMatcher.bestMatch(listOf(title), hits.map { TitleMatcher.Candidate(it, listOf(it.title)) })
                if (match != null) {
                    val resolved = ResolvedTitle(candidate.id, match)
                    store.put(key, resolved)
                    logcat(LogPriority.INFO, tag = TAG) { "'$title' resolved by ${candidate.id}" }
                    return resolved
                }
                logcat(LogPriority.INFO, tag = TAG) { "'$title' has no match in ${candidate.id}" }
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                report(candidate.id, false)
                logcat(LogPriority.WARN, tag = TAG) { "${candidate.id} failed for '$title': $e" }
            }
        }
        return null
    }

    /** Forget a mapping that turned out not to work, the next open searches again. */
    suspend fun forget(title: String) = store.remove(TitleMatcher.normalize(title))

    companion object {
        const val TAG = "TitleResolver"
    }
}
