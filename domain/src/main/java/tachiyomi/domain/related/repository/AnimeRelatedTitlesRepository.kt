package tachiyomi.domain.related.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.related.model.RelatedTitles

/** Cache of what the providers said about an anime, and its resolved provider ids. */
interface AnimeRelatedTitlesRepository : RelatedTitlesStore {

    fun subscribe(animeId: Long): Flow<RelatedTitles>
}
