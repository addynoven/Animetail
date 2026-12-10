package tachiyomi.domain.related

import tachiyomi.domain.related.model.RelatedTitles
import kotlin.time.Duration.Companion.days

/**
 * How long an answer about an entry may be reused. A finished standalone title is not going to get a sequel
 * next week, an airing one may be announced any day.
 */
object RelatedCachePolicy {

    /** Airing or not yet released: a sequel or spin-off may be announced soon. */
    val AIRING_TTL: Long = 3.days.inWholeMilliseconds

    /** Finished and standalone: nothing is expected to change. */
    val STANDALONE_FINISHED_TTL: Long = 30.days.inWholeMilliseconds

    /** Part of a franchise, or the provider did not say. */
    val DEFAULT_TTL: Long = 7.days.inWholeMilliseconds

    fun ttlMillis(titles: RelatedTitles): Long = when {
        titles.finished == false -> AIRING_TTL
        titles.finished == true && !titles.showsOrderSection -> STANDALONE_FINISHED_TTL
        else -> DEFAULT_TTL
    }
}
