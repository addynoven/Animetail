package eu.kanade.domain.related

import eu.kanade.tachiyomi.ui.entries.manga.RelatedManga
import eu.kanade.tachiyomi.ui.entries.manga.RelatedManga.Companion.removeDuplicates
import eu.kanade.tachiyomi.ui.entries.manga.RelatedManga.Companion.sorted
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.entries.manga.model.Manga

/** The order the suggestions are shown in: extension, keywords (Komikku's order), then the genre search. */
class RelatedMangaOrderTest {

    private fun manga(url: String) = Manga.create().copy(url = url, ogTitle = url)

    private val current = Manga.create().copy(url = "/current", ogTitle = "Berserk")

    private val extension = RelatedManga.Success("", listOf(manga("/e1"), manga("/e2")))
    private val exact = RelatedManga.Success("berserk", listOf(manga("/e2"), manga("/k1")))
    private val word = RelatedManga.Success("guts", listOf(manga("/k1"), manga("/w1"), manga("/current")))
    private val genre = RelatedManga.Success("", listOf(manga("/w1"), manga("/g1")), isGenre = true)

    private fun shown(vararg groups: RelatedManga) =
        groups.toList().sorted(current).removeDuplicates(current)
            .filterIsInstance<RelatedManga.Success>()
            .map { it.mangaList.map { m -> m.url } }

    @Test
    fun `groups come in order, extension then keywords then genres, whatever order they arrived in`() {
        shown(genre, word, exact, extension) shouldBe
            listOf(listOf("/e1", "/e2"), listOf("/k1"), listOf("/w1"), listOf("/g1"))
    }

    @Test
    fun `an entry is shown once, in its first group, and the open entry never`() {
        val all = shown(extension, exact, word, genre).flatten()

        all.distinct() shouldBe all
        ("/current" in all) shouldBe false
    }

    @Test
    fun `a genre group is a group of its own even without a keyword`() {
        val sorted = listOf(genre, extension).sorted(current).filterIsInstance<RelatedManga.Success>()

        sorted.map { it.isGenre } shouldBe listOf(false, true)
    }

    @Test
    fun `a failed tier leaves the others in place`() {
        shown(extension, genre) shouldBe listOf(listOf("/e1", "/e2"), listOf("/w1", "/g1"))
    }
}
