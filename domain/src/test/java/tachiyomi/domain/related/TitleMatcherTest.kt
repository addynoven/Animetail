package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TitleMatcherTest {

    private fun best(query: String, vararg candidates: Pair<String, List<String>>): String? {
        return TitleMatcher.bestMatch(
            listOf(query),
            candidates.map { (name, titles) -> TitleMatcher.Candidate(name, titles) },
        )
    }

    @Test
    fun `normalized titles are equal regardless of case, accents and punctuation`() {
        TitleMatcher.isSameTitle("Fullmetal Alchemist: Brotherhood", "fullmetal alchemist brotherhood") shouldBe true
        TitleMatcher.isSameTitle("Pokémon", "Pokemon") shouldBe true
        TitleMatcher.isSameTitle("Re:Zero", "Re Zero") shouldBe true
        TitleMatcher.isSameTitle("Naruto", "Naruto Shippuden") shouldBe false
    }

    @Test
    fun `a different season is never a match`() {
        TitleMatcher.similarity("Mob Psycho 100", "Mob Psycho 100 II") shouldBe 0.0
        TitleMatcher.similarity("Kaguya-sama: Love is War 2nd Season", "Kaguya-sama: Love is War") shouldBe 0.0
        (TitleMatcher.similarity("Overlord Season 3", "Overlord III") > 0.0) shouldBe true
        TitleMatcher.similarity("Overlord Season 3", "Overlord IV") shouldBe 0.0
    }

    @Test
    fun `season one and the bare title are the same show`() {
        (TitleMatcher.similarity("Attack on Titan", "Attack on Titan Season 1") > 0.7) shouldBe true
    }

    @Test
    fun `ordinals and roman numerals read as the same number`() {
        TitleMatcher.numbers(TitleMatcher.normalize("Title 2nd Season")) shouldBe setOf(2)
        TitleMatcher.numbers(TitleMatcher.normalize("Title II")) shouldBe setOf(2)
        TitleMatcher.numbers(TitleMatcher.normalize("Title Part 2")) shouldBe setOf(2)
        TitleMatcher.numbers(TitleMatcher.normalize("Title Season 1")) shouldBe emptySet()
    }

    @Test
    fun `picks the candidate with a matching alternative title`() {
        best(
            "Shingeki no Kyojin",
            "attack" to listOf("Attack on Titan", "Shingeki no Kyojin"),
            "other" to listOf("Kyojin no Hoshi"),
        ) shouldBe "attack"
    }

    @Test
    fun `a close but not confident title is no match`() {
        best("One Piece", "film" to listOf("One Piece Film Gold")) shouldBe null
        best("Dragon Ball Z", "db" to listOf("Dragon Ball")) shouldBe null
        best("Totally unrelated", "x" to listOf("Another thing")) shouldBe null
    }

    @Test
    fun `tiny typos still match`() {
        best("Fullmetal Alchemist Brotherhod", "fma" to listOf("Fullmetal Alchemist: Brotherhood")) shouldBe "fma"
    }

    @Test
    fun `on a tie the first candidate wins`() {
        best("Naruto", "first" to listOf("Naruto"), "second" to listOf("Naruto")) shouldBe "first"
    }

    @Test
    fun `non latin titles are compared too`() {
        TitleMatcher.isSameTitle("進撃の巨人", "進撃の巨人") shouldBe true
        TitleMatcher.isSameTitle("進撃の巨人", "鬼滅の刃") shouldBe false
    }

    @Test
    fun `empty titles never match`() {
        TitleMatcher.similarity("", "") shouldBe 0.0
        TitleMatcher.isSameTitle("!!!", "???") shouldBe false
    }
}
