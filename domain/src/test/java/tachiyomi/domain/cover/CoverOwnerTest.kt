package tachiyomi.domain.cover

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata
import tachiyomi.domain.cover.model.CoverOwner
import tachiyomi.domain.cover.model.coverOwnerOf
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.asMangaCover

class CoverOwnerTest {

    @Test
    fun resolvesMangaAndAnimeModels() {
        val manga = Manga.create().copy(id = 7)
        val anime = Anime.create().copy(id = 9)
        assertEquals(CoverOwner(CoverEntryType.MANGA, 7), coverOwnerOf(manga))
        assertEquals(CoverOwner(CoverEntryType.MANGA, 7), coverOwnerOf(manga.asMangaCover()))
        assertEquals(CoverOwner(CoverEntryType.ANIME, 9), coverOwnerOf(anime))
        assertEquals(CoverOwner(CoverEntryType.ANIME, 9), coverOwnerOf(anime.asAnimeCover()))
    }

    @Test
    fun otherModelsHaveNoOwner() {
        assertNull(coverOwnerOf("https://example.com/cover.jpg"))
        assertNull(coverOwnerOf(null))
    }

    @Test
    fun metadataMatchesItsCoverKey() {
        val meta = CoverMetadata(CoverEntryType.MANGA, 1, coverKey = "a")
        assertEquals(true, meta.matches("a"))
        assertEquals(false, meta.matches("b"))
        assertEquals(true, meta.matches(null))
        assertEquals(true, meta.copy(coverKey = null).matches("b"))
    }

    @Test
    fun entryTypeKeysRoundTrip() {
        CoverEntryType.entries.forEach { assertEquals(it, CoverEntryType.fromKey(it.key)) }
        assertNull(CoverEntryType.fromKey("novel"))
    }
}
