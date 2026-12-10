package tachiyomi.domain.browse

import kotlinx.serialization.Serializable

/** One title in a Browse row or result list. It always opens in the source it came from ([sourceKey]). */
@Serializable
data class BrowseTitle(
    /** Unique key: the source and the url inside it. */
    val id: String,
    val title: String,
    val coverUrl: String,
    /** Id of the default-source entry (`mangafire`, ...) this title was listed by. */
    val sourceKey: String,
    /** The title's url inside that source, as the extension gave it. */
    val url: String,
)

@Serializable
data class BrowseRow(val key: String, val title: String, val titles: List<BrowseTitle>)

@Serializable
data class BrowsePage(val titles: List<BrowseTitle>, val hasNext: Boolean)

/** A source (an installed extension) that Browse can list. Every function may throw; a throw means the source failed. */
interface BrowseSource {
    val id: String
    suspend fun popular(page: Int = 1): BrowsePage

    /** Null when the source has no "latest" list. */
    suspend fun latest(): BrowsePage?

    /** Titles of this year/season built from the source's own filters, null when it has no usable filter. */
    suspend fun seasonal(): BrowsePage?
    suspend fun search(query: String, page: Int): BrowsePage
}

data class CachedEntry(val json: String, val storedAt: Long)

interface BrowseCache {
    suspend fun get(key: String): CachedEntry?
    suspend fun put(key: String, json: String, storedAt: Long)
}

/** Every source failed. */
class BrowseUnavailableException : Exception("No source answered")
