package eu.kanade.domain.related

import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/**
 * Puts an entry's genres into the extension's own filters, so a filtered browse of the source lists entries of the
 * same genres. Only what the extension exposes is used: a group (or list) of check boxes, tri-states or a select
 * named like a genre or tag, matched to the genre names without regard to case. An extension with no such filter
 * gives nothing, and the tier is skipped.
 */
object GenreFilterMapper {

    /** Most genres put in the filters at once: sources combine them with AND, more of them find nothing. */
    const val MAX_GENRES = 2

    private val GROUP_NAME = Regex("genre|tag|categor|theme|g[eé]nero|g[eé]nre", RegexOption.IGNORE_CASE)

    /** One choice of a filter: [name] is what the user sees, [include] turns it on. */
    class Option(val name: String, val include: () -> Unit)

    /** A set of choices. Only one can be on when [single] (a select). */
    class Choices(val groupName: String, val options: List<Option>, val single: Boolean = false)

    /** @return how many genres were put in the filters, 0 when the extension has no genre filter that fits. */
    fun apply(filters: FilterList, genres: List<String>, maxGenres: Int = MAX_GENRES): Int {
        return apply(filters.toChoices(), genres, maxGenres)
    }

    fun apply(filters: AnimeFilterList, genres: List<String>, maxGenres: Int = MAX_GENRES): Int {
        return apply(filters.toChoices(), genres, maxGenres)
    }

    fun apply(choices: List<Choices>, genres: List<String>, maxGenres: Int = MAX_GENRES): Int {
        val wanted = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (wanted.isEmpty()) return 0
        // Groups called genre/tag first; an extension that names them otherwise is searched as a whole.
        val named = choices.filter { GROUP_NAME.containsMatchIn(it.groupName) }
        val candidates = named.ifEmpty { choices }

        var applied = 0
        val singleUsed = mutableSetOf<Choices>()
        for (genre in wanted) {
            if (applied >= maxGenres) break
            val hit = candidates.firstNotNullOfOrNull { choice ->
                if (choice in singleUsed) return@firstNotNullOfOrNull null
                choice.options.firstOrNull { it.name.trim().equals(genre, ignoreCase = true) }?.let { choice to it }
            } ?: continue
            hit.second.include()
            if (hit.first.single) singleUsed += hit.first
            applied++
        }
        return applied
    }

    private fun FilterList.toChoices(): List<Choices> = buildList {
        val loose = mutableListOf<Option>()
        for (filter in this@toChoices) {
            when (filter) {
                is Filter.Group<*> -> add(Choices(filter.name, filter.state.mapNotNull { it.asOption() }))
                else -> filter.asSelect()?.let { add(it) } ?: filter.asOption()?.let { loose += it }
            }
        }
        if (loose.isNotEmpty()) add(Choices("", loose))
    }

    private fun Any?.asOption(): Option? = when (this) {
        is Filter.CheckBox -> Option(name) { state = true }
        is Filter.TriState -> Option(name) { state = Filter.TriState.STATE_INCLUDE }
        else -> null
    }

    private fun Filter<*>.asSelect(): Choices? {
        val select = this as? Filter.Select<*> ?: return null
        return Choices(
            groupName = name,
            options = select.values.mapIndexed { index, value -> Option(value.toString()) { select.state = index } },
            single = true,
        )
    }

    private fun AnimeFilterList.toChoices(): List<Choices> = buildList {
        val loose = mutableListOf<Option>()
        for (filter in this@toChoices) {
            when (filter) {
                is AnimeFilter.Group<*> -> add(Choices(filter.name, filter.state.mapNotNull { it.asAnimeOption() }))
                else -> filter.asAnimeSelect()?.let { add(it) } ?: filter.asAnimeOption()?.let { loose += it }
            }
        }
        if (loose.isNotEmpty()) add(Choices("", loose))
    }

    private fun Any?.asAnimeOption(): Option? = when (this) {
        is AnimeFilter.CheckBox -> Option(name) { state = true }
        is AnimeFilter.TriState -> Option(name) { state = AnimeFilter.TriState.STATE_INCLUDE }
        else -> null
    }

    private fun AnimeFilter<*>.asAnimeSelect(): Choices? {
        val select = this as? AnimeFilter.Select<*> ?: return null
        return Choices(
            groupName = name,
            options = select.values.mapIndexed { index, value -> Option(value.toString()) { select.state = index } },
            single = true,
        )
    }
}
