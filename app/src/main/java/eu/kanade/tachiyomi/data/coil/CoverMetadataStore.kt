package eu.kanade.tachiyomi.data.coil

import androidx.compose.runtime.mutableStateMapOf
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata
import tachiyomi.domain.cover.repository.CoverMetadataRepository

/**
 * In-memory view of the persisted cover colors and ratios, readable synchronously from composition.
 *
 * Idea taken from Komikku's `MangaCoverMetadata` (Apache-2.0, original authors Jays2Kings and cuong-tran).
 * Unlike Komikku it persists to a small database table instead of a preference string set, and it covers
 * anime as well.
 *
 * Reads go through a snapshot state map, so a composable reading a color is recomposed when the color arrives
 * later (for example while the library is scrolled for the first time).
 */
@Inject
@SingleIn(AppScope::class)
class CoverMetadataStore(
    private val repository: CoverMetadataRepository,
) {

    private data class Key(val type: CoverEntryType, val id: Long)

    private val entries = mutableStateMapOf<Key, CoverMetadata>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var isLoaded: Boolean = false
        private set

    /** Fills the memory cache from the database. Safe to call more than once. */
    suspend fun load() {
        val stored = repository.getAll()
        stored.forEach { entries.putIfAbsent(Key(it.type, it.entryId), it) }
        isLoaded = true
    }

    fun loadAsync() {
        scope.launch {
            try {
                load()
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load cover metadata" }
            }
        }
    }

    fun get(type: CoverEntryType, entryId: Long): CoverMetadata? = entries[Key(type, entryId)]

    fun getDominantColor(type: CoverEntryType, entryId: Long): Int? = get(type, entryId)?.dominantColor

    fun getVibrantColor(type: CoverEntryType, entryId: Long): Int? = get(type, entryId)?.vibrantColor

    fun getTitleTextColor(type: CoverEntryType, entryId: Long): Int? = get(type, entryId)?.titleTextColor

    fun getRatio(type: CoverEntryType, entryId: Long): Float? = get(type, entryId)?.ratio

    /**
     * Whether the cover has to be decoded. False when its colors are already known for the same [coverKey],
     * which is the common case, so most displayed covers cost nothing.
     */
    fun needsUpdate(type: CoverEntryType, entryId: Long, coverKey: String?): Boolean {
        val known = get(type, entryId) ?: return true
        return !known.matches(coverKey) || known.dominantColor == null || known.vibrantColor == null
    }

    /**
     * Stores [metadata] in memory and, for library entries, in the database. Entries that are not in the
     * library stay in memory only so browsing does not grow the table.
     */
    suspend fun save(metadata: CoverMetadata, persist: Boolean) {
        entries[Key(metadata.type, metadata.entryId)] = metadata
        if (persist) repository.upsert(metadata)
    }

    fun saveAsync(metadata: CoverMetadata, persist: Boolean) {
        entries[Key(metadata.type, metadata.entryId)] = metadata
        if (!persist) return
        scope.launch {
            try {
                repository.upsert(metadata)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to save cover metadata" }
            }
        }
    }

    suspend fun remove(type: CoverEntryType, entryId: Long) {
        entries.remove(Key(type, entryId))
        repository.delete(type, entryId)
    }
}
