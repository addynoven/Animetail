package eu.kanade.tachiyomi.data.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import mihon.domain.extension.model.ContentWarning
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import tachiyomi.domain.related.RelationEdge
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedFamily
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.service.GraphCandidate
import tachiyomi.domain.related.service.GraphNode
import tachiyomi.domain.related.service.GraphRelatedProvider
import tachiyomi.domain.related.service.RelatedGraphApi
import tachiyomi.domain.related.service.RelatedProvider
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Related titles from MyAnimeList through Jikan (`api.jikan.moe/v4`), the second provider: relations walked into
 * an order, adaptations, and MAL's recommendations. See `docs/related-providers.md`.
 *
 * Jikan allows 3 requests a second and 60 a minute, the client stays under both. A relations answer holds names
 * and MAL ids only (no cover, no format), and calls a light novel a manga, so novels are not asked at all.
 */
@Inject
class JikanRelatedProvider(
    private val network: NetworkHelper,
    private val sourcePreferences: SourcePreferences,
) : RelatedProvider {

    override val id: String = ID

    private val json = Json { ignoreUnknownKeys = true }

    private val client by lazy {
        network.client.newBuilder()
            .rateLimit(permits = 3, period = 1.seconds)
            .rateLimit(permits = 50, period = 1.minutes)
            .withRelatedTimeouts()
            .build()
    }

    override suspend fun resolve(query: RelatedQuery): String? =
        if (supports(query)) provider(query).resolve(query) else null

    override suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant): RelatedTitles =
        if (supports(query)) provider(query).fetch(externalId, query, want) else RelatedTitles.EMPTY

    private fun supports(query: RelatedQuery) = query.type != RelatedEntryType.NOVEL

    private fun provider(query: RelatedQuery) = GraphRelatedProvider(
        id = ID,
        api = JikanApi(query.type),
        allowAdult = { ContentWarning.NSFW in sourcePreferences.enabledContentWarnings.get() },
    )

    private inner class JikanApi(private val type: RelatedEntryType) : RelatedGraphApi {

        private val path = if (type == RelatedEntryType.ANIME) "anime" else "manga"
        private val format = if (type == RelatedEntryType.ANIME) FORMAT_ANIME else FORMAT_MANGA

        override suspend fun search(query: RelatedQuery): List<GraphCandidate> {
            val url = "$BASE_URL/$path".toHttpUrl().newBuilder()
                .addQueryParameter("q", query.title)
                .addQueryParameter("limit", "10")
                .build()
            val results = get<SearchResponse>(url.toString())?.data.orEmpty()
            return results
                // Light novels are not asked for, so they must not be matched to a manga either.
                .filter { it.type?.contains("novel", ignoreCase = true) != true }
                .map { GraphCandidate(it.malId.toString(), it.allTitles()) }
        }

        override suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode> {
            return ids.mapNotNull { id ->
                val relations = get<RelationsResponse>("$BASE_URL/$path/$id/relations") ?: return@mapNotNull null
                val adaptations = mutableListOf<RelatedMedia>()
                val edges = relations.data.flatMap { group ->
                    group.entry.mapNotNull { entry ->
                        val neighbor = entry.toRelated(RelatedKind.OTHER)
                        val neighborType = if (entry.type == "anime") RelatedEntryType.ANIME else RelatedEntryType.MANGA
                        if (group.relation == "Adaptation") {
                            RelatedFamily.adaptationKind(type, neighborType)?.let { kind ->
                                adaptations += neighbor.copy(kind = kind)
                                return@mapNotNull null
                            }
                        }
                        val kind = group.relation.toKind() ?: return@mapNotNull null
                        if (neighborType != type) return@mapNotNull null
                        RelationEdge(kind, neighbor.copy(kind = kind))
                    }
                }
                val recommendations = if (withRecommendations) {
                    get<RecommendationsResponse>("$BASE_URL/$path/$id/recommendations")?.data.orEmpty()
                        .mapNotNull { it.entry }
                        .take(GraphRelatedProvider.MAX_RECOMMENDATIONS * 2)
                        .map { it.toRecommendation() }
                } else {
                    emptyList()
                }
                GraphNode(
                    // Relations carry no title for the node itself: the provider falls back to the entry's own.
                    media = RelatedMedia(ID, id, title = "", format = format, kind = RelatedKind.CURRENT),
                    edges = edges,
                    recommendations = recommendations,
                    adaptations = adaptations,
                )
            }
        }

        private fun MalEntry.toRelated(kind: RelatedKind) = RelatedMedia(
            providerId = ID,
            externalId = malId.toString(),
            title = name.orEmpty(),
            format = if (type == "anime") FORMAT_ANIME else FORMAT_MANGA,
            kind = kind,
        )

        private fun RecommendedEntry.toRecommendation() = RelatedMedia(
            providerId = ID,
            externalId = malId.toString(),
            title = title.orEmpty(),
            coverUrl = images?.jpg?.largeImageUrl ?: images?.jpg?.imageUrl,
            format = format,
            kind = RelatedKind.RECOMMENDATION,
        )

        private suspend inline fun <reified T> get(url: String): T? = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            client.getBodyOrNull(request)?.let { json.decodeFromString<T>(it) }
        }
    }

    private fun String?.toKind(): RelatedKind? = when (this) {
        "Prequel" -> RelatedKind.PREQUEL
        "Sequel" -> RelatedKind.SEQUEL
        "Parent story", "Full story" -> RelatedKind.PARENT
        "Side story" -> RelatedKind.SIDE_STORY
        "Spin-off" -> RelatedKind.SPIN_OFF
        "Alternative version", "Alternative setting" -> RelatedKind.ALTERNATIVE
        "Adaptation" -> RelatedKind.ADAPTATION
        "Summary" -> RelatedKind.SUMMARY
        "Other" -> RelatedKind.OTHER
        // "Character" only says they share a character.
        else -> null
    }

    @Serializable
    private data class SearchResponse(val data: List<SearchItem>? = null)

    @Serializable
    private data class SearchItem(
        @SerialName("mal_id") val malId: Int,
        val type: String? = null,
        val title: String? = null,
        @SerialName("title_english") val titleEnglish: String? = null,
        @SerialName("title_japanese") val titleJapanese: String? = null,
        val titles: List<TitleItem>? = null,
        @SerialName("title_synonyms") val titleSynonyms: List<String>? = null,
    ) {
        fun allTitles(): List<String> =
            listOfNotNull(title, titleEnglish, titleJapanese) + titles.orEmpty().mapNotNull { it.title } +
                titleSynonyms.orEmpty()
    }

    @Serializable
    private data class TitleItem(val title: String? = null)

    @Serializable
    private data class RelationsResponse(val data: List<RelationGroup> = emptyList())

    @Serializable
    private data class RelationGroup(val relation: String? = null, val entry: List<MalEntry> = emptyList())

    @Serializable
    private data class MalEntry(
        @SerialName("mal_id") val malId: Int,
        val type: String? = null,
        val name: String? = null,
    )

    @Serializable
    private data class RecommendationsResponse(val data: List<RecommendationItem> = emptyList())

    @Serializable
    private data class RecommendationItem(val entry: RecommendedEntry? = null)

    @Serializable
    private data class RecommendedEntry(
        @SerialName("mal_id") val malId: Int,
        val title: String? = null,
        val images: Images? = null,
    )

    @Serializable
    private data class Images(val jpg: Jpg? = null)

    @Serializable
    private data class Jpg(
        @SerialName("image_url") val imageUrl: String? = null,
        @SerialName("large_image_url") val largeImageUrl: String? = null,
    )

    companion object {
        const val ID = "jikan"
        private const val BASE_URL = "https://api.jikan.moe/v4"

        /** Jikan relations do not give the format, only anime or manga. */
        private const val FORMAT_ANIME = "ANIME"
        private const val FORMAT_MANGA = "MANGA"
    }
}
