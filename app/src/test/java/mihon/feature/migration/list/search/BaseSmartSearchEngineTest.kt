package mihon.feature.migration.list.search

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** The title lookup a tapped recommendation runs in the chosen source (the Komikku SmartSearch pick). */
class BaseSmartSearchEngineTest {

    private class Engine : BaseSmartSearchEngine<String>() {
        override fun getTitle(result: String) = result

        suspend fun find(title: String, results: (String) -> List<String>) = deepSearch(results, title)
    }

    @Test
    fun `the closest title wins`() = runTest {
        val engine = Engine()

        val found = engine.find("One Piece") { listOf("One Piece Party", "One Piece", "Piece of Cake") }

        found shouldBe "One Piece"
    }

    @Test
    fun `punctuation and a bracketed tag do not matter`() = runTest {
        val engine = Engine()

        val found = engine.find("Re:Zero") { listOf("Re Zero [Official]", "Zero no Tsukaima") }

        found shouldBe "Re Zero [Official]"
    }

    @Test
    fun `nothing similar is not found`() = runTest {
        val engine = Engine()

        val found = engine.find("Berserk") { listOf("Cooking Diary", "Space Pirates") }

        found shouldBe null
    }

    @Test
    fun `a longer title is found by its longest words`() = runTest {
        val engine = Engine()
        val queries = mutableListOf<String>()

        val found = engine.find("The Extraordinary Adventures of Detective Holmes") { query ->
            queries += query
            if (query == "extraordinary adventures") listOf("The Extraordinary Adventures of Detective Holmes") else emptyList()
        }

        found shouldBe "The Extraordinary Adventures of Detective Holmes"
        (queries.size > 1) shouldBe true
    }
}
