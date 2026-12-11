package tachiyomi.domain.cover.model

import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaCover

/** The entry a cover image request belongs to. */
data class CoverOwner(val type: CoverEntryType, val entryId: Long)

/** Resolves the owner of the model passed to a cover composable, or null for anything that is not an entry cover. */
fun coverOwnerOf(data: Any?): CoverOwner? {
    return when (data) {
        is Manga -> CoverOwner(CoverEntryType.MANGA, data.id)
        is MangaCover -> CoverOwner(CoverEntryType.MANGA, data.mangaId)
        is Anime -> CoverOwner(CoverEntryType.ANIME, data.id)
        is AnimeCover -> CoverOwner(CoverEntryType.ANIME, data.animeId)
        else -> null
    }
}
