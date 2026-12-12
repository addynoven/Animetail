package eu.kanade.domain.related

import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class GenreFilterMapperTest {

    private class Box(name: String) : Filter.CheckBox(name)
    private class Tri(name: String) : Filter.TriState(name)
    private class Genres(name: String, items: List<Filter<*>>) : Filter.Group<Filter<*>>(name, items)
    private class Pick(name: String, values: Array<String>) : Filter.Select<String>(name, values)
    private class Title(name: String) : Filter.Text(name)

    @Test
    fun `genres are put in the check boxes of the genre group, without regard to case`() {
        val action = Box("Action")
        val drama = Box("Drama")
        val romance = Box("Romance")
        val status = Box("Ongoing")
        val filters = FilterList(
            Title("Title"),
            Genres("Status", listOf(status)),
            Genres("Genres", listOf(action, drama, romance)),
        )

        val applied = GenreFilterMapper.apply(filters, listOf("action", " DRAMA ", "Romance"))

        // Two at most: sources combine them with AND.
        applied shouldBe 2
        action.state shouldBe true
        drama.state shouldBe true
        romance.state shouldBe false
        status.state shouldBe false
    }

    @Test
    fun `a tri-state is included and a genre the extension does not have is skipped`() {
        val action = Tri("Action")
        val filters = FilterList(Genres("Tags", listOf(action, Tri("Horror"))))

        val applied = GenreFilterMapper.apply(filters, listOf("Isekai", "Action"))

        applied shouldBe 1
        action.state shouldBe Filter.TriState.STATE_INCLUDE
    }

    @Test
    fun `a select takes one genre only`() {
        val pick = Pick("Genre", arrayOf("All", "Action", "Drama"))
        val filters = FilterList(pick)

        val applied = GenreFilterMapper.apply(filters, listOf("Drama", "Action"))

        applied shouldBe 1
        pick.state shouldBe 2
    }

    @Test
    fun `an extension with no genre filter gives nothing and changes nothing`() {
        val title = Title("Title")
        val sort = Box("Newest first")
        val filters = FilterList(title, Genres("Sort", listOf(sort)))

        GenreFilterMapper.apply(filters, listOf("Action")) shouldBe 0
        GenreFilterMapper.apply(FilterList(), listOf("Action")) shouldBe 0
        sort.state shouldBe false
    }

    @Test
    fun `an entry without genres gives nothing`() {
        val action = Box("Action")

        GenreFilterMapper.apply(FilterList(Genres("Genres", listOf(action))), emptyList()) shouldBe 0
        action.state shouldBe false
    }

    @Test
    fun `a group not named like a genre is still searched when there is no genre group`() {
        val action = Box("Action")
        val filters = FilterList(Genres("Filters", listOf(action)))

        GenreFilterMapper.apply(filters, listOf("Action")) shouldBe 1
        action.state shouldBe true
    }

    @Test
    fun `anime filters work the same way`() {
        class ABox(name: String) : AnimeFilter.CheckBox(name)
        class AGroup(name: String, items: List<AnimeFilter<*>>) : AnimeFilter.Group<AnimeFilter<*>>(name, items)
        val action = ABox("Action")
        val filters = AnimeFilterList(AGroup("Genres", listOf(action, ABox("Drama"))))

        GenreFilterMapper.apply(filters, listOf("action")) shouldBe 1
        action.state shouldBe true
    }

    @Test
    fun `a slow-down answer is told from an ordinary failure`() {
        val limited = listOf(
            eu.kanade.tachiyomi.network.HttpException(429),
            eu.kanade.tachiyomi.network.HttpException(403),
            eu.kanade.tachiyomi.network.HttpException(503),
            RuntimeException("wrapped", eu.kanade.tachiyomi.network.HttpException(429)),
            eu.kanade.tachiyomi.network.interceptor.CloudflareBypassException(),
        )
        limited.all { RelatedProviderSetup.isRateLimited(it) } shouldBe true
        RelatedProviderSetup.isRateLimited(eu.kanade.tachiyomi.network.HttpException(404)) shouldBe false
        RelatedProviderSetup.isRateLimited(java.io.IOException("timeout")) shouldBe false
    }
}
