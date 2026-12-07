package eu.kanade.tachiyomi.ui.browse.manga.source.browse

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Lightweight serializer/deserializer for Manga [FilterList] used by saved searches.
 */
object MangaFilterSerializer {
    fun serialize(filters: FilterList): JsonArray = buildJsonArray {
        filters.forEach { add(serializeFilter(it)) }
    }

    private fun serializeFilter(filter: Filter<*>): JsonObject = buildJsonObject {
        when (filter) {
            is Filter.Text -> {
                put("type", "TEXT")
                put("state", filter.state)
            }
            is Filter.CheckBox -> {
                put("type", "CHECKBOX")
                put("state", filter.state)
            }
            is Filter.TriState -> {
                put("type", "TRISTATE")
                put("state", filter.state)
            }
            is Filter.Select<*> -> {
                put("type", "SELECT")
                put("state", filter.state)
            }
            is Filter.Sort -> {
                put("type", "SORT")
                filter.state?.let { s ->
                    put(
                        "state",
                        buildJsonObject {
                            put("index", s.index)
                            put("ascending", s.ascending)
                        },
                    )
                }
            }
            is Filter.Group<*> -> {
                put("type", "GROUP")
                put(
                    "state",
                    buildJsonArray {
                        filter.state.forEach { item ->
                            if (item is Filter<*>) add(serializeFilter(item))
                        }
                    },
                )
            }
            else -> put("type", "IGNORED")
        }
    }

    fun deserialize(filters: FilterList, json: JsonArray) {
        filters.forEachIndexed { index, filter ->
            val obj = json.getOrNull(index)?.jsonObject ?: return@forEachIndexed
            deserializeFilter(filter, obj)
        }
    }

    private fun deserializeFilter(filter: Filter<*>, obj: JsonObject) {
        val stateEl = obj["state"] ?: return
        when (filter) {
            is Filter.Text -> (stateEl as? JsonPrimitive)?.content?.let { filter.state = it }
            is Filter.CheckBox -> (stateEl as? JsonPrimitive)?.booleanOrNull?.let { filter.state = it }
            is Filter.TriState -> (stateEl as? JsonPrimitive)?.intOrNull?.let { filter.state = it }
            is Filter.Select<*> -> (stateEl as? JsonPrimitive)?.intOrNull?.let { filter.state = it }
            is Filter.Sort -> {
                val s = stateEl.jsonObject
                val idx = s["index"]?.jsonPrimitive?.intOrNull
                val asc = s["ascending"]?.jsonPrimitive?.booleanOrNull
                if (idx != null && asc != null) {
                    filter.state = Filter.Sort.Selection(idx, asc)
                }
            }
            is Filter.Group<*> -> {
                val arr = stateEl.jsonArray
                filter.state.forEachIndexed { idx, item ->
                    if (item is Filter<*>) {
                        val sub = arr.getOrNull(idx)?.jsonObject ?: return@forEachIndexed
                        deserializeFilter(item, sub)
                    }
                }
            }
            else -> Unit
        }
    }
}
