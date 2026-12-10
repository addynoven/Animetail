package tachiyomi.domain.related.repository

import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.service.RelatedIdStore

/** Cache of what the providers said about one kind of entry (anime today, manga and novels later). */
interface RelatedTitlesStore : RelatedIdStore {

    /** When the cached answer stops being good, or `null` when nothing was cached. */
    suspend fun getExpiresAt(entryId: Long): Long?

    suspend fun read(entryId: Long): RelatedTitles

    suspend fun replace(entryId: Long, titles: RelatedTitles, fetchedAt: Long, expiresAt: Long)
}
