package tachiyomi.domain.related.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.service.RelatedIdStore

/** Cache of what the providers said about an anime. It also is the anime's [RelatedIdStore]. */
interface AnimeRelatedTitlesRepository : RelatedIdStore {

    fun subscribe(animeId: Long): Flow<RelatedTitles>

    suspend fun getFetchedAt(animeId: Long): Long?

    suspend fun replace(animeId: Long, titles: RelatedTitles, fetchedAt: Long)
}
