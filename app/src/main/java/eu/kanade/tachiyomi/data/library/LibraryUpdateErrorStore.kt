package eu.kanade.tachiyomi.data.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class LibraryUpdateErrorItem(
    val entryId: Long,
    val isManga: Boolean,
    val title: String,
    val sourceName: String,
    val error: String,
    val timestamp: Long = System.currentTimeMillis(),
)

/**
 * Lightweight persistent store for failed library updates across both Manga and Anime.
 */
object LibraryUpdateErrorStore {
    private const val FILE_NAME = "library_update_errors.json"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val _errors = MutableStateFlow<List<LibraryUpdateErrorItem>>(emptyList())
    private var loaded = false

    fun errorsFlow(context: Context): StateFlow<List<LibraryUpdateErrorItem>> {
        ensureLoaded(context)
        return _errors.asStateFlow()
    }

    fun record(context: Context, items: List<LibraryUpdateErrorItem>) {
        if (items.isEmpty()) return
        synchronized(lock) {
            ensureLoadedLocked(context)
            val incomingKeys = items.map { it.isManga to it.entryId }.toSet()
            val merged = (items + _errors.value.filterNot { (it.isManga to it.entryId) in incomingKeys })
                .sortedByDescending { it.timestamp }
                .take(500)
            saveLocked(context, merged)
        }
    }

    fun remove(context: Context, entryId: Long, isManga: Boolean) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            saveLocked(context, _errors.value.filterNot { it.entryId == entryId && it.isManga == isManga })
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            saveLocked(context, emptyList())
        }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(lock) {
            ensureLoadedLocked(context)
        }
    }

    private fun ensureLoadedLocked(context: Context) {
        if (loaded) return
        val file = File(context.filesDir, FILE_NAME)
        _errors.value = if (file.exists()) {
            runCatching { json.decodeFromString<List<LibraryUpdateErrorItem>>(file.readText()) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        loaded = true
    }

    private fun saveLocked(context: Context, items: List<LibraryUpdateErrorItem>) {
        _errors.value = items
        loaded = true
        runCatching {
            File(context.filesDir, FILE_NAME).writeText(json.encodeToString(items))
        }
    }
}
