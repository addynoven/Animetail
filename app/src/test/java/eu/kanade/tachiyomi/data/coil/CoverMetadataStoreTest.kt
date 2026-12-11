package eu.kanade.tachiyomi.data.coil

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata
import tachiyomi.domain.cover.repository.CoverMetadataRepository

class CoverMetadataStoreTest {

    private class FakeRepository(initial: List<CoverMetadata> = emptyList()) : CoverMetadataRepository {
        val rows = initial.toMutableList()
        override suspend fun getAll() = rows.toList()
        override suspend fun upsert(metadata: CoverMetadata) {
            rows.removeAll { it.type == metadata.type && it.entryId == metadata.entryId }
            rows += metadata
        }
        override suspend fun delete(type: CoverEntryType, entryId: Long) {
            rows.removeAll { it.type == type && it.entryId == entryId }
        }
    }

    private fun meta(
        type: CoverEntryType = CoverEntryType.MANGA,
        id: Long = 1,
        key: String? = "url",
        dominant: Int? = 0xFF112233.toInt(),
        vibrant: Int? = 0xFF445566.toInt(),
    ) = CoverMetadata(type, id, key, dominant, vibrant, 0xFFFFFFFF.toInt(), 0.7f)

    @Test
    fun loadFillsMemoryFromTheDatabase() = runTest {
        val store = CoverMetadataStore(FakeRepository(listOf(meta(id = 5), meta(CoverEntryType.ANIME, 5))))
        assertNull(store.get(CoverEntryType.MANGA, 5))
        store.load()
        assertTrue(store.isLoaded)
        assertEquals(0xFF112233.toInt(), store.getDominantColor(CoverEntryType.MANGA, 5))
        assertEquals(0xFF445566.toInt(), store.getVibrantColor(CoverEntryType.ANIME, 5))
        assertEquals(0.7f, store.getRatio(CoverEntryType.MANGA, 5))
    }

    @Test
    fun mangaAndAnimeWithTheSameIdDoNotCollide() = runTest {
        val store = CoverMetadataStore(FakeRepository())
        store.save(meta(CoverEntryType.MANGA, 1, dominant = 1), persist = false)
        store.save(meta(CoverEntryType.ANIME, 1, dominant = 2), persist = false)
        assertEquals(1, store.getDominantColor(CoverEntryType.MANGA, 1))
        assertEquals(2, store.getDominantColor(CoverEntryType.ANIME, 1))
    }

    @Test
    fun onlyLibraryEntriesArePersisted() = runTest {
        val repo = FakeRepository()
        val store = CoverMetadataStore(repo)
        store.save(meta(id = 1), persist = true)
        store.save(meta(id = 2), persist = false)
        assertEquals(listOf(1L), repo.rows.map { it.entryId })
        assertEquals(0xFF112233.toInt(), store.getDominantColor(CoverEntryType.MANGA, 2))
    }

    @Test
    fun needsUpdateIsFalseOnlyWhenKnownForTheSameCover() = runTest {
        val store = CoverMetadataStore(FakeRepository())
        assertTrue(store.needsUpdate(CoverEntryType.MANGA, 1, "url"))
        store.save(meta(key = "url"), persist = false)
        assertFalse(store.needsUpdate(CoverEntryType.MANGA, 1, "url"))
        assertTrue(store.needsUpdate(CoverEntryType.MANGA, 1, "other-url"))
        store.save(meta(key = "url", vibrant = null), persist = false)
        assertTrue(store.needsUpdate(CoverEntryType.MANGA, 1, "url"))
    }

    @Test
    fun removeForgetsTheEntry() = runTest {
        val repo = FakeRepository()
        val store = CoverMetadataStore(repo)
        store.save(meta(), persist = true)
        store.remove(CoverEntryType.MANGA, 1)
        assertNull(store.get(CoverEntryType.MANGA, 1))
        assertTrue(repo.rows.isEmpty())
    }
}
