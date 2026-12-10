package tachiyomi.domain.browse

import kotlinx.serialization.Serializable

/** One title in a Browse row or result list, the same shape whichever provider answered. */
@Serializable
data class BrowseTitle(
    /** Unique, provider-scoped key, such as `md:<uuid>` or `al:<id>`. */
    val id: String,
    val title: String,
    val coverUrl: String,
    /** Latest chapter or a rank, shown under the title. */
    val subtitle: String = "",
    val status: String? = null,
    /** Set when the title is a MangaDex title, so it can be opened by exact id. */
    val mangadexId: String? = null,
    /** Which service the data came from (`mangadex`, `anilist`). */
    val origin: String,
)

@Serializable
data class BrowseRow(val key: String, val title: String, val titles: List<BrowseTitle>)

@Serializable
data class BrowsePage(val titles: List<BrowseTitle>, val hasNext: Boolean)

/** A discovery service. Both functions may throw; a throw counts as a failure of the provider. */
interface BrowseProvider {
    val id: String
    suspend fun homeRows(): List<BrowseRow>
    suspend fun search(query: String, page: Int): BrowsePage
}

data class CachedEntry(val json: String, val storedAt: Long)

interface BrowseCache {
    suspend fun get(key: String): CachedEntry?
    suspend fun put(key: String, json: String, storedAt: Long)
}

/**
 * @property origin the provider that answered, or `cache` for saved data
 * @property stale the data is past its time to live (a refresh is on its way or failed)
 * @property offline every provider failed, these are the last saved results
 */
data class BrowseResult<T>(val value: T, val origin: String, val stale: Boolean = false, val offline: Boolean = false)

class BrowseUnavailableException : Exception("No provider answered and nothing is saved")
