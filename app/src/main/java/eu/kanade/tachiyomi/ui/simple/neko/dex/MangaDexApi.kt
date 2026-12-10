/*
 * Queries adapted from Neko (https://github.com/nekomangaorg/Neko), Apache License 2.0:
 * MangaDexService, SearchHandler, LatestChapterHandler, ListHandler and MangaDex.fetchHomePageInfo.
 * Rewritten on plain OkHttp, without Neko's Retrofit and result types. Used for the Simple Browse home rows,
 * Simple search and the title statistics only; reading and downloading go through the installed MangaDex
 * source like any other manga.
 */
package eu.kanade.tachiyomi.ui.simple.neko.dex

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** One cover in a row or a result list. [uuid] is the MangaDex id; the app's own entry is made on tap. */
data class DexTitle(
    val uuid: String,
    val title: String,
    val coverUrl: String,
    val subtitle: String = "",
)

enum class DexRowKind { POPULAR_NEW, LATEST, SEASONAL, DEV_PICKS, RECENTLY_ADDED }

data class DexRow(val kind: DexRowKind, val title: String, val titles: List<DexTitle>)

/** What the title page header shows besides this app's own data. */
data class DexDetails(
    val originalLanguage: String?,
    val rating: Double?,
    val follows: Int?,
    val comments: Int?,
)

data class DexPage(val titles: List<DexTitle>, val hasNext: Boolean)

/** MangaDex returned a challenge or other non-JSON page instead of data. */
class DexBlockedException : java.io.IOException("MangaDex returned a challenge page instead of data")

class MangaDexApi(
    private val network: NetworkHelper,
    private val json: Json,
    // MangaDex language code of the titles to show; only titles with chapters in it are listed
    private val language: String = defaultLanguage(),
) {
    private val ratings = listOf("safe", "suggestive")

    // MangaDex answers browser-like User-Agents (the app's default) with an anti-bot challenge page, so the
    // requests carry a plain app User-Agent, like the MangaDex extension does.
    private val client get() = network.client
    private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend inline fun <reified T> get(url: String): T = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(3) { attempt ->
            try {
                val request = GET(url, Headers.headersOf("User-Agent", USER_AGENT))
                val body = client.newCall(request).awaitSuccess().use { response ->
                    val type = response.header("Content-Type").orEmpty()
                    val text = response.body.string()
                    if (!type.contains("json") || text.trimStart().startsWith("<")) throw DexBlockedException()
                    text
                }
                return@withContext lenient.decodeFromString<T>(body)
            } catch (e: DexBlockedException) {
                last = e
            } catch (e: java.io.IOException) {
                last = e
            }
            kotlinx.coroutines.delay(500L * (attempt + 1))
        }
        throw last!!
    }

    private fun url(path: String, params: List<Pair<String, String>>): String {
        val builder = (BASE + path).toHttpUrl().newBuilder()
        params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build().toString()
    }

    private fun MangaDataDto.toTitle(subtitle: String = ""): DexTitle {
        val cover = relationships.firstOrNull { it.type == "cover_art" }?.attributes?.fileName
        return DexTitle(
            uuid = id,
            title = pickTitle(attributes.title, attributes.originalLanguage),
            coverUrl = if (cover != null) "$CDN/covers/$id/$cover.512.jpg" else "",
            subtitle = subtitle,
        )
    }

    suspend fun home(): List<DexRow> = coroutineScope {
        val popular = async { runCatching { popularNew() }.getOrNull() }
        val latest = async { runCatching { latestChapters() }.getOrNull() }
        val seasonal = async {
            runCatching {
                val id = get<SeasonalDto>(SEASONAL_URL).id
                list(id).shuffled()
            }.getOrNull()
        }
        val picks = async { runCatching { list(DEV_PICKS_ID).shuffled() }.getOrNull() }
        val added = async { runCatching { recentlyAdded() }.getOrNull() }
        listOfNotNull(
            popular.await()?.let { DexRow(DexRowKind.POPULAR_NEW, "Popular new titles", it) },
            latest.await()?.let { DexRow(DexRowKind.LATEST, "Latest uploads", it) },
            seasonal.await()?.let { DexRow(DexRowKind.SEASONAL, "Seasonal", it) },
            picks.await()?.let { DexRow(DexRowKind.DEV_PICKS, "Staff picks", it) },
            added.await()?.let { DexRow(DexRowKind.RECENTLY_ADDED, "Recently added", it) },
        ).filter { it.titles.isNotEmpty() }
    }

    private suspend fun mangaList(extra: List<Pair<String, String>>): MangaListDto {
        val params = buildList {
            add("includes[]" to "cover_art")
            ratings.forEach { add("contentRating[]" to it) }
            // Neko only hides empty titles in some rows; here every row, search and random hide them
            add("hasAvailableChapters" to "true")
            add("availableTranslatedLanguage[]" to language)
            addAll(extra)
        }
        return get(url("/manga", params))
    }

    private suspend fun popularNew(): List<DexTitle> {
        val since = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, -1)
        }.time
        val dto = mangaList(
            listOf(
                "limit" to "20",
                "order[followedCount]" to "desc",
                "createdAtSince" to dateFormat.format(since),
            ),
        )
        return dto.data.shuffled().mapIndexed { i, m -> m.toTitle("No. ${i + 1}") }
    }

    private suspend fun recentlyAdded(): List<DexTitle> =
        mangaList(listOf("limit" to "20", "order[createdAt]" to "desc")).data.map { it.toTitle() }

    private suspend fun latestChapters(): List<DexTitle> {
        val chapters = get<ChapterListDto>(
            url(
                "/chapter",
                buildList {
                    add("order[readableAt]" to "desc")
                    add("includeFutureUpdates" to "0")
                    add("limit" to "50")
                    add("translatedLanguage[]" to language)
                    ratings.forEach { add("contentRating[]" to it) }
                },
            ),
        )
        val byManga = chapters.data.groupBy { c -> c.relationships.first { it.type == "manga" }.id }
        val ids = byManga.keys.toList()
        if (ids.isEmpty()) return emptyList()
        val manga = mangaList(
            buildList {
                add("limit" to ids.size.toString())
                ids.forEach { add("ids[]" to it) }
            },
        ).data.associateBy { it.id }
        return ids.mapNotNull { manga[it] }.map { m ->
            val c = byManga.getValue(m.id).first().attributes
            m.toTitle(buildString {
                c.volume?.let { append("Vol. $it ") }
                c.chapter?.let { append("Ch. $it") }
            }.trim())
        }
    }

    private suspend fun list(id: String): List<DexTitle> {
        val list = get<ListDto>(url("/list/$id", emptyList()))
        val ids = list.data.relationships.filter { it.type == "manga" }.map { it.id }.take(20)
        if (ids.isEmpty()) return emptyList()
        val manga = mangaList(
            buildList {
                add("limit" to ids.size.toString())
                ids.forEach { add("ids[]" to it) }
            },
        )
        return manga.data.map { it.toTitle() }
    }

    suspend fun search(query: String, page: Int): DexPage {
        val dto = mangaList(
            buildList {
                add("limit" to "20")
                add("offset" to ((page - 1) * 20).toString())
                if (query.isNotBlank()) add("title" to query.trim())
                add(if (query.isBlank()) "order[followedCount]" to "desc" else "order[relevance]" to "desc")
            },
        )
        return DexPage(dto.data.map { it.toTitle() }, dto.limit + dto.offset < dto.total)
    }

    /** /manga/random takes no chapter filter (400), so draw a few and keep the first one with chapters. */
    suspend fun random(): DexTitle? {
        repeat(RANDOM_TRIES) {
            val candidate = runCatching {
                get<MangaDto>(
                    url(
                        "/manga/random",
                        buildList {
                            add("includes[]" to "cover_art")
                            ratings.forEach { add("contentRating[]" to it) }
                        },
                    ),
                ).data
            }.getOrNull() ?: return@repeat
            val hasChapters = runCatching {
                mangaList(listOf("limit" to "1", "ids[]" to candidate.id)).data.isNotEmpty()
            }.getOrDefault(false)
            if (hasChapters) return candidate.toTitle()
        }
        return null
    }

    suspend fun details(uuid: String): DexDetails? = coroutineScope {
        val stats = async {
            runCatching {
                get<StatisticResponseDto>(url("/statistics/manga/$uuid", emptyList())).statistics[uuid]
            }.getOrNull()
        }
        val language = async {
            runCatching { get<MangaDto>(url("/manga/$uuid", emptyList())).data.attributes.originalLanguage }.getOrNull()
        }
        val s = stats.await()
        val l = language.await()
        if (s == null && l == null) {
            null
        } else {
            DexDetails(l, s?.rating?.average ?: s?.rating?.bayesian, s?.follows, s?.comments?.repliesCount)
        }
    }

    private fun pickTitle(titles: Map<String, String?>, originalLanguage: String): String =
        titles["en"] ?: titles[originalLanguage] ?: titles["$originalLanguage-ro"]
            ?: titles.values.firstNotNullOfOrNull { it } ?: ""

    companion object {
        private const val RANDOM_TRIES = 6

        /** The device language as a MangaDex language code, English when unsure. */
        fun defaultLanguage(): String = when (val l = java.util.Locale.getDefault().language) {
            "", "und" -> "en"
            "in" -> "id"
            "iw" -> "he"
            else -> l
        }

        private val UUID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

        /** The MangaDex id in an entry url such as /manga/<uuid>, or null for any other source. */
        fun uuidOf(url: String): String? = UUID.find(url)?.value

        private const val USER_AGENT = "Animetail/1.0 (Android)"
        const val BASE = "https://api.mangadex.org"
        const val CDN = "https://uploads.mangadex.org"
        private const val SEASONAL_URL = "https://antsylich.github.io/mangadex-seasonal/seasonal-list.min.json"
        private const val DEV_PICKS_ID = "805ba886-dd99-4aa4-b460-4bd7c7b71352" // MangaDex staff picks list
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
}
