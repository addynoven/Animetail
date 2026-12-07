package eu.kanade.tachiyomi.ui.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persists manual drag-and-drop library item ordering per category for both Manga and Anime.
 */
object LibraryCustomOrderStore {
    private const val FILE_NAME = "library_custom_order.json"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val _orders = MutableStateFlow<Map<String, List<Long>>>(emptyMap())
    private var loaded = false

    fun ordersFlow(context: Context): StateFlow<Map<String, List<Long>>> {
        ensureLoaded(context)
        return _orders.asStateFlow()
    }

    fun key(isManga: Boolean, categoryId: Long): String = "${if (isManga) "manga" else "anime"}:$categoryId"

    fun <T> sort(
        context: Context,
        isManga: Boolean,
        categoryId: Long,
        items: List<T>,
        idOf: (T) -> Long,
    ): List<T> {
        ensureLoaded(context)
        val order = _orders.value[key(isManga, categoryId)].orEmpty()
        if (order.isEmpty()) return items
        val indexMap = order.withIndex().associate { it.value to it.index }
        return items.sortedWith(compareBy { indexMap[idOf(it)] ?: Int.MAX_VALUE })
    }

    fun saveOrder(
        context: Context,
        isManga: Boolean,
        categoryId: Long,
        orderedIds: List<Long>,
    ) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            val next = _orders.value.toMutableMap().apply {
                put(key(isManga, categoryId), orderedIds)
            }
            _orders.value = next
            runCatching {
                File(context.filesDir, FILE_NAME).writeText(json.encodeToString(next))
            }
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
        _orders.value = if (file.exists()) {
            runCatching { json.decodeFromString<Map<String, List<Long>>>(file.readText()) }
                .getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        loaded = true
    }
}
