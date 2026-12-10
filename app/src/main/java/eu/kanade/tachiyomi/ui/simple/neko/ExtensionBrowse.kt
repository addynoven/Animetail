package eu.kanade.tachiyomi.ui.simple.neko

import android.content.Context
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.domain.browse.BrowseCache
import tachiyomi.domain.browse.BrowsePage
import tachiyomi.domain.browse.BrowseSource
import tachiyomi.domain.browse.BrowseTitle
import tachiyomi.domain.browse.CachedEntry
import java.io.File
import java.util.Calendar

/**
 * An installed extension as a Browse source. Every call runs on the IO dispatcher: extensions do blocking
 * network and HTML work, and calling them from the main thread throws NetworkOnMainThreadException.
 */
class ExtensionBrowseSource(override val id: String, val source: CatalogueSource) : BrowseSource {

    private fun MangasPage.toPage() = BrowsePage(
        mangas.map { BrowseTitle("$id:${it.url}", it.title, it.thumbnail_url.orEmpty(), id, it.url) },
        hasNextPage,
    )

    override suspend fun popular(page: Int) = withContext(Dispatchers.IO) { source.getPopularManga(page).toPage() }

    override suspend fun latest() = if (source.supportsLatest) {
        withContext(Dispatchers.IO) { source.getLatestUpdates(1).toPage() }
    } else {
        null
    }

    override suspend fun seasonal(): BrowsePage? = withContext(Dispatchers.IO) {
        val filters = source.getFilterList()
        if (!applySeasonalFilters(filters)) return@withContext null
        source.getSearchManga(1, "", filters).toPage()
    }

    override suspend fun search(query: String, page: Int) =
        withContext(Dispatchers.IO) { source.getSearchManga(page, query, FilterList()).toPage() }

    companion object {
        /**
         * Sets the source's own filters to "this year, trending / newest first": the year (a select or a group
         * of year check boxes) to the current year, and the sort to the first of trending, popular, new,
         * latest. Returns false when none of the filters exist (the source then has no Seasonal row).
         */
        fun applySeasonalFilters(filters: FilterList): Boolean {
            val year = Calendar.getInstance().get(Calendar.YEAR).toString()
            var changed = false
            filters.forEach { f ->
                when {
                    f.name.contains("year", ignoreCase = true) -> changed = selectOption(f, listOf(year)) || changed
                    f.name.contains("sort", ignoreCase = true) || f.name.contains("order", ignoreCase = true) ->
                        changed = selectOption(f, SORT_PREFERENCE) || changed
                }
            }
            return changed
        }

        private val SORT_PREFERENCE = listOf("trending", "popular", "new", "latest", "recent")

        private fun selectOption(filter: Filter<*>, wanted: List<String>): Boolean {
            when (filter) {
                is Filter.Select<*> -> {
                    val i = pick(filter.values.map { it.toString() }, wanted) ?: return false
                    filter.state = i
                    return true
                }
                is Filter.Sort -> {
                    val i = pick(filter.values.toList(), wanted) ?: return false
                    filter.state = Filter.Sort.Selection(i, ascending = false)
                    return true
                }
                is Filter.Group<*> -> {
                    val boxes = filter.state.filterIsInstance<Filter.CheckBox>()
                    val i = pick(boxes.map { it.name }, wanted) ?: return false
                    boxes[i].state = true
                    return true
                }
                else -> return false
            }
        }

        /** The index of the first option matching the earliest wanted word. */
        private fun pick(options: List<String>, wanted: List<String>): Int? {
            for (w in wanted) {
                val i = options.indexOfFirst { it.contains(w, ignoreCase = true) }
                if (i >= 0) return i
            }
            return null
        }
    }
}

/** Saved rows as small files in the cache folder (the system may clear them, which is fine). */
class FileBrowseCache(context: Context) : BrowseCache {
    private val dir = File(context.cacheDir, "simple_browse").apply { mkdirs() }

    private fun file(key: String) = File(dir, key.hashCode().toUInt().toString(16) + ".json")

    override suspend fun get(key: String): CachedEntry? = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(key)
            if (!f.exists()) return@runCatching null
            CachedEntry(json = f.readText(), storedAt = f.lastModified())
        }.getOrNull()
    }

    override suspend fun put(key: String, json: String, storedAt: Long) {
        withContext(Dispatchers.IO) {
            runCatching { file(key).apply { writeText(json); setLastModified(storedAt) } }
        }
    }
}
