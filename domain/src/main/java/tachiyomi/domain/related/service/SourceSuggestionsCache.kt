package tachiyomi.domain.related.service

/**
 * What the source searches (the extension's list, keywords, genres) found for an entry, kept for the related cache's
 * time so opening the entry again does not send the requests again. In memory, a restart forgets it; the providers'
 * answer has its own database cache. Holds at most [maxEntries], the oldest goes first.
 */
class SourceSuggestionsCache<T : Any>(
    private val maxEntries: Int = 64,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Item<T>(val value: T, val expiresAt: Long)

    private val items = object : LinkedHashMap<Long, Item<T>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Item<T>>?) = size > maxEntries
    }

    fun get(entryId: Long): T? = synchronized(items) {
        val item = items[entryId] ?: return null
        if (now() >= item.expiresAt) {
            items.remove(entryId)
            null
        } else {
            item.value
        }
    }

    fun put(entryId: Long, value: T, ttlMs: Long) {
        synchronized(items) { items[entryId] = Item(value, now() + ttlMs) }
    }

    fun remove(entryId: Long) {
        synchronized(items) { items.remove(entryId) }
    }
}
