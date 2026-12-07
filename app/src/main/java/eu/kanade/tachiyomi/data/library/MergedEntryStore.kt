package eu.kanade.tachiyomi.data.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persists merged entry relationships (primary entry ID -> list of secondary entry IDs)
 * so chapters/episodes from multiple sources appear in one unified list.
 */
object MergedEntryStore {
    private const val FILE_NAME = "merged_entries.json"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val _merges = MutableStateFlow<Map<String, List<Long>>>(emptyMap())
    private var loaded = false

    fun mergesFlow(context: Context): StateFlow<Map<String, List<Long>>> {
        ensureLoaded(context)
        return _merges.asStateFlow()
    }

    fun key(isManga: Boolean, primaryId: Long): String = "${if (isManga) "manga" else "anime"}:$primaryId"

    fun getMergedIds(context: Context, isManga: Boolean, primaryId: Long): List<Long> {
        ensureLoaded(context)
        return _merges.value[key(isManga, primaryId)].orEmpty()
    }

    fun addMerge(context: Context, isManga: Boolean, primaryId: Long, secondaryId: Long) {
        if (primaryId == secondaryId) return
        synchronized(lock) {
            ensureLoadedLocked(context)
            val k = key(isManga, primaryId)
            val existing = _merges.value[k].orEmpty()
            if (secondaryId in existing) return
            val next = _merges.value.toMutableMap().apply {
                put(k, existing + secondaryId)
            }
            saveLocked(context, next)
        }
    }

    fun removeMerge(context: Context, isManga: Boolean, primaryId: Long, secondaryId: Long) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            val k = key(isManga, primaryId)
            val existing = _merges.value[k].orEmpty()
            val updated = existing.filterNot { it == secondaryId }
            val next = _merges.value.toMutableMap().apply {
                if (updated.isEmpty()) remove(k) else put(k, updated)
            }
            saveLocked(context, next)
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
        _merges.value = if (file.exists()) {
            runCatching { json.decodeFromString<Map<String, List<Long>>>(file.readText()) }
                .getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        loaded = true
    }

    private fun saveLocked(context: Context, map: Map<String, List<Long>>) {
        _merges.value = map
        loaded = true
        runCatching {
            File(context.filesDir, FILE_NAME).writeText(json.encodeToString(map))
        }
    }
}
