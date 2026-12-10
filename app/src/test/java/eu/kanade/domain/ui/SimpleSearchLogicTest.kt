package eu.kanade.domain.ui

import eu.kanade.domain.ui.model.ContentKind
import eu.kanade.domain.ui.model.SimpleHit
import eu.kanade.domain.ui.model.kindOf
import eu.kanade.domain.ui.model.mergeSimpleHits
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SimpleSearchLogicTest {

    private fun hit(source: String, title: String, kind: ContentKind = ContentKind.MANGA) =
        SimpleHit(kind, source, title, title)

    @Test
    fun `results interleave across sources in priority order`() {
        val merged = mergeSimpleHits(
            listOf(
                listOf(hit("A", "one"), hit("A", "two")),
                listOf(hit("B", "three"), hit("B", "four")),
            ),
        )
        assertEquals(listOf("one", "three", "two", "four"), merged.map { it.title })
    }

    @Test
    fun `the same title from two sources is shown once from the first source`() {
        val merged = mergeSimpleHits(
            listOf(listOf(hit("A", "One Piece")), listOf(hit("B", "one piece!"))),
        )
        assertEquals(1, merged.size)
        assertEquals("A", merged.single().sourceName)
    }

    @Test
    fun `same title of different kinds is kept`() {
        val merged = mergeSimpleHits(
            listOf(listOf(hit("A", "Berserk")), listOf(hit("B", "Berserk", ContentKind.ANIME))),
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun `no sources gives no results`() {
        assertEquals(emptyList<SimpleHit<String>>(), mergeSimpleHits(emptyList<List<SimpleHit<String>>>()))
    }

    @Test
    fun `source kinds`() {
        assertEquals(ContentKind.ANIME, kindOf(isVideo = true, isNovel = false))
        assertEquals(ContentKind.NOVELS, kindOf(isVideo = false, isNovel = true))
        assertEquals(ContentKind.MANGA, kindOf(isVideo = false, isNovel = false))
    }
}
