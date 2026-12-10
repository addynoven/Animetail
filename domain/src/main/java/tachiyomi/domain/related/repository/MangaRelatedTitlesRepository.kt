package tachiyomi.domain.related.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.related.model.RelatedTitles

/** Cache of what the providers said about a manga or a novel, and its resolved provider ids. */
interface MangaRelatedTitlesRepository : RelatedTitlesStore {

    fun subscribe(mangaId: Long): Flow<RelatedTitles>
}
