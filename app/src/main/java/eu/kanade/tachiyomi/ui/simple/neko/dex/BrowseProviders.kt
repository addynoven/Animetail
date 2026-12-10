/*
 * The discovery providers behind the Simple Browse screen, in the order the chain asks them.
 * The MangaDex one wraps [MangaDexApi]; the AniList one posts GraphQL list and search queries to the public
 * AniList API (the same service the related-titles engine uses, with the same rate limit and timeouts).
 */
package eu.kanade.tachiyomi.ui.simple.neko.dex

import android.content.Context
import eu.kanade.tachiyomi.data.related.withRelatedTimeouts
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.browse.BrowseCache
import tachiyomi.domain.browse.BrowsePage
import tachiyomi.domain.browse.BrowseProvider
import tachiyomi.domain.browse.BrowseRow
import tachiyomi.domain.browse.BrowseTitle
import tachiyomi.domain.browse.CachedEntry
import tachiyomi.domain.browse.ResolveHit
import tachiyomi.domain.browse.ResolveStore
import tachiyomi.domain.browse.ResolvedTitle
import java.io.File
import kotlin.time.Duration.Companion.minutes

class MangaDexBrowseProvider(private val api: MangaDexApi) : BrowseProvider {
    override val id = "mangadex"

    private fun DexTitle.toBrowse() = BrowseTitle(
        id = "md:$uuid",
        title = title,
        coverUrl = coverUrl,
        subtitle = subtitle,
        mangadexId = uuid,
        origin = id,
    )

    override suspend fun homeRows() = api.home().map { row ->
        BrowseRow(row.kind.name, row.title, row.titles.map { it.toBrowse() })
    }

    override suspend fun search(query: String, page: Int): BrowsePage {
        val p = api.search(query, page)
        return BrowsePage(p.titles.map { it.toBrowse() }, p.hasNext)
    }
}

class AnilistBrowseProvider(
    network: NetworkHelper,
    private val json: Json,
) : BrowseProvider {
    override val id = "anilist"

    private val client = network.client.newBuilder()
        .rateLimit(permits = 80, period = 1.minutes)
        .withRelatedTimeouts()
        .build()

    @Serializable private class Response(val data: Data? = null)
    @Serializable private class Data(val Page: PageDto? = null)
    @Serializable private class PageDto(val pageInfo: Info? = null, val media: List<Media> = emptyList())
    @Serializable private class Info(val hasNextPage: Boolean = false)
    @Serializable private class Media(
        val id: Long,
        val title: Names? = null,
        val coverImage: Cover? = null,
        val status: String? = null,
        val chapters: Int? = null,
    )
    @Serializable private class Names(val romaji: String? = null, val english: String? = null)
    @Serializable private class Cover(val large: String? = null)

    private suspend fun page(sort: String, page: Int, search: String? = null): PageDto = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", QUERY)
            put(
                "variables",
                buildJsonObject {
                    put("page", page)
                    put("perPage", 20)
                    put("sort", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive(sort))))
                    if (!search.isNullOrBlank()) put("search", search.trim())
                },
            )
        }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("https://graphql.anilist.co").post(body).build()
        client.newCall(request).awaitSuccess().use { response ->
            val text = response.body.string()
            json.decodeFromString<Response>(text).data?.Page ?: error("AniList returned no page")
        }
    }

    private fun Media.toBrowse(rank: String = "") = BrowseTitle(
        id = "al:$id",
        title = title?.english ?: title?.romaji ?: "",
        coverUrl = coverImage?.large.orEmpty(),
        subtitle = rank.ifBlank { chapters?.let { "Ch. $it" }.orEmpty() },
        status = when (status) {
            "RELEASING" -> "Ongoing"
            "FINISHED" -> "Completed"
            "HIATUS" -> "On hiatus"
            "CANCELLED" -> "Cancelled"
            else -> null
        },
        origin = this@AnilistBrowseProvider.id,
    )

    override suspend fun homeRows(): List<BrowseRow> = coroutineScope {
        val rows = listOf(
            Triple("TRENDING", "Trending", "TRENDING_DESC"),
            Triple("POPULAR", "Popular", "POPULARITY_DESC"),
            Triple("UPDATED", "Recently updated", "UPDATED_AT_DESC"),
            Triple("ADDED", "Recently added", "ID_DESC"),
        ).map { (key, title, sort) -> async { BrowseRow(key, title, page(sort, 1).media.map { it.toBrowse() }) } }
        rows.map { it.await() }.filter { it.titles.isNotEmpty() }
    }

    override suspend fun search(query: String, page: Int): BrowsePage {
        val p = page(if (query.isBlank()) "POPULARITY_DESC" else "SEARCH_MATCH", page, query)
        return BrowsePage(p.media.map { it.toBrowse() }, p.pageInfo?.hasNextPage == true)
    }

    private companion object {
        const val QUERY = "query(\$page:Int,\$perPage:Int,\$sort:[MediaSort],\$search:String){" +
            "Page(page:\$page,perPage:\$perPage){pageInfo{hasNextPage}" +
            "media(type:MANGA,sort:\$sort,search:\$search,isAdult:false){id title{romaji english} " +
            "coverImage{large} status chapters}}}"
    }
}

/** Saved answers as small files in the cache folder (the system may clear them, which is fine). */
class FileBrowseCache(context: Context) : BrowseCache {
    private val dir = File(context.cacheDir, "browse_chain").apply { mkdirs() }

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

/** The title to extension mapping, kept as one small JSON map in app state (not in backups). */
class PrefResolveStore(preferenceStore: PreferenceStore, private val json: Json) : ResolveStore {
    private val pref = preferenceStore.getString(
        tachiyomi.core.common.preference.Preference.appStateKey("simple_title_resolution"),
        "{}",
    )

    @Serializable private class Entry(val candidateId: String, val title: String, val url: String, val thumb: String? = null)

    private fun read(): MutableMap<String, Entry> =
        runCatching { json.decodeFromString<Map<String, Entry>>(pref.get()).toMutableMap() }.getOrDefault(mutableMapOf())

    private fun write(map: Map<String, Entry>) {
        // Keep it small: the newest 300
        val trimmed = if (map.size > 300) map.entries.toList().takeLast(300).associate { it.key to it.value } else map
        pref.set(json.encodeToString(trimmed))
    }

    private val lock = Any()

    override suspend fun get(normalizedTitle: String): ResolvedTitle? = synchronized(lock) { read()[normalizedTitle] }?.let {
        ResolvedTitle(it.candidateId, ResolveHit(it.title, it.url, it.thumb))
    }

    override suspend fun put(normalizedTitle: String, resolved: ResolvedTitle) {
        synchronized(lock) {
            val map = read()
            map.remove(normalizedTitle)
            map[normalizedTitle] = Entry(resolved.candidateId, resolved.hit.title, resolved.hit.url, resolved.hit.thumbnailUrl)
            write(map)
        }
    }

    override suspend fun remove(normalizedTitle: String) {
        synchronized(lock) {
            val map = read()
            if (map.remove(normalizedTitle) != null) write(map)
        }
    }

    // Negative results: "<title>|<candidateId>" -> epoch millis of when it had nothing; newest 300
    private val deadPref = preferenceStore.getString(
        tachiyomi.core.common.preference.Preference.appStateKey("simple_title_dead_sources"),
        "{}",
    )

    private fun readDead(): MutableMap<String, Long> =
        runCatching { json.decodeFromString<Map<String, Long>>(deadPref.get()).toMutableMap() }.getOrDefault(mutableMapOf())

    override suspend fun markDead(normalizedTitle: String, candidateId: String, now: Long) {
        synchronized(lock) {
            val map = readDead()
            val key = "$normalizedTitle|$candidateId"
            map.remove(key)
            map[key] = now
            val trimmed = if (map.size > 300) map.entries.toList().takeLast(300).associate { it.key to it.value } else map
            deadPref.set(json.encodeToString(trimmed))
        }
    }

    override suspend fun deadSince(normalizedTitle: String, candidateId: String): Long? =
        synchronized(lock) { readDead()["$normalizedTitle|$candidateId"] }

    override suspend fun clearDead(normalizedTitle: String) {
        synchronized(lock) {
            val map = readDead()
            if (map.keys.removeAll { it.startsWith("$normalizedTitle|") }) deadPref.set(json.encodeToString(map as Map<String, Long>))
        }
    }
}
