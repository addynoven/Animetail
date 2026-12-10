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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mihon.domain.extension.model.ContentWarning
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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

/**
 * Related titles from MangaUpdates (`api.mangaupdates.com/v1`), the last provider, for manga and novels only:
 * its related series (mostly side stories, spin-offs and "adapted from") and its user recommendations.
 * `category_recommendations` is a genre list and is not used. See `docs/related-providers.md`.
 *
 * One request per series. Related entries carry a name only, no cover, year or format: a related novel is told
 * from a manga by the ` (Novel)` suffix MangaUpdates puts on every novel title.
 */
@Inject
class MangaUpdatesRelatedProvider(
    private val network: NetworkHelper,
    private val sourcePreferences: SourcePreferences,
) : RelatedProvider {

    override val id: String = ID

    private val json = Json { ignoreUnknownKeys = true }

    private val client by lazy {
        network.client.newBuilder()
            .rateLimit(permits = 30, period = 1.minutes)
            .withRelatedTimeouts()
            .build()
    }

    private val provider by lazy {
        GraphRelatedProvider(
            id = ID,
            api = MangaUpdatesApi(),
            allowAdult = { ContentWarning.NSFW in sourcePreferences.enabledContentWarnings.get() },
        )
    }

    override suspend fun resolve(query: RelatedQuery): String? =
        if (supports(query)) provider.resolve(query) else null

    override suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant): RelatedTitles =
        if (supports(query)) provider.fetch(externalId, query, want) else RelatedTitles.EMPTY

    private fun supports(query: RelatedQuery) = query.type != RelatedEntryType.ANIME

    private inner class MangaUpdatesApi : RelatedGraphApi {

        override suspend fun search(query: RelatedQuery): List<GraphCandidate> {
            val body = buildJsonObject {
                put("search", query.title)
                put("stype", "title")
                put("perpage", 10)
            }.toString()
            val request = Request.Builder()
                .url("$BASE_URL/series/search")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val response = send<SearchResponse>(request) ?: return emptyList()
            return response.results.mapNotNull { it.record }
                .filter { familyOf(it.type) == query.type }
                .map { GraphCandidate(it.seriesId.toString(), listOfNotNull(it.title)) }
        }

        override suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode> {
            return ids.mapNotNull { id ->
                val request = Request.Builder().url("$BASE_URL/series/$id").build()
                send<Series>(request)?.toNode(withRecommendations)
            }
        }

        private suspend inline fun <reified T> send(request: Request): T? = withContext(Dispatchers.IO) {
            client.getBodyOrNull(request)?.let { json.decodeFromString<T>(it) }
        }
    }

    private fun Series.toNode(withRecommendations: Boolean): GraphNode {
        val family = familyOf(type)
        val adaptations = mutableListOf<RelatedMedia>()
        val edges = relatedSeries.mapNotNull { related ->
            val neighborFamily = nameFamily(related.relatedSeriesName)
            val relation = related.relationType.orEmpty()
            val media = related.toMedia(neighborFamily)
            val isAdaptationLink = relation == "Adapted From" || relation == "Adapted To"
            // A manga made from a novel is listed under the novel as a "Spin-Off", under the manga as "Adapted From".
            val isNovelsManga = family == RelatedEntryType.NOVEL && relation == "Spin-Off"
            if (isAdaptationLink || isNovelsManga) {
                val kind = RelatedFamily.adaptationKind(family, neighborFamily)
                if (kind != null) {
                    adaptations += media.copy(kind = kind)
                    return@mapNotNull null
                }
            }
            val kind = relation.toKind()
            if (neighborFamily != family) return@mapNotNull null
            RelationEdge(kind, media.copy(kind = kind))
        }
        return GraphNode(
            media = RelatedMedia(
                providerId = ID,
                externalId = seriesId.toString(),
                title = title.orEmpty(),
                coverUrl = image?.url?.original,
                format = formatOf(family),
                year = year?.content?.take(4)?.toIntOrNull(),
                kind = RelatedKind.CURRENT,
            ),
            edges = edges,
            recommendations = if (withRecommendations) {
                recommendations
                    .filter { nameFamily(it.seriesName) == family }
                    .take(GraphRelatedProvider.MAX_RECOMMENDATIONS * 2)
                    .map {
                        RelatedMedia(
                            providerId = ID,
                            externalId = it.seriesId.toString(),
                            title = it.seriesName.orEmpty(),
                            coverUrl = it.seriesImage?.url?.original,
                            format = formatOf(family),
                            kind = RelatedKind.RECOMMENDATION,
                        )
                    }
            } else {
                emptyList()
            },
            adaptations = adaptations,
            finished = completed,
        )
    }

    private fun RelatedSeries.toMedia(family: RelatedEntryType) = RelatedMedia(
        providerId = ID,
        externalId = relatedSeriesId.toString(),
        title = relatedSeriesName.orEmpty(),
        format = formatOf(family),
        kind = RelatedKind.OTHER,
    )

    private fun familyOf(type: String?): RelatedEntryType =
        if (type.equals("Novel", ignoreCase = true)) RelatedEntryType.NOVEL else RelatedEntryType.MANGA

    private fun nameFamily(name: String?): RelatedEntryType =
        if (name?.trimEnd()?.endsWith("(Novel)") == true) RelatedEntryType.NOVEL else RelatedEntryType.MANGA

    private fun formatOf(family: RelatedEntryType) = if (family == RelatedEntryType.NOVEL) "NOVEL" else "MANGA"

    private fun String.toKind(): RelatedKind = when (this) {
        "Prequel" -> RelatedKind.PREQUEL
        "Sequel" -> RelatedKind.SEQUEL
        "Side Story" -> RelatedKind.SIDE_STORY
        "Spin-Off" -> RelatedKind.SPIN_OFF
        "Alternate Story", "Alternate Version" -> RelatedKind.ALTERNATIVE
        "Main Story", "Parent Story" -> RelatedKind.PARENT
        "Adapted From", "Adapted To" -> RelatedKind.ADAPTATION
        else -> RelatedKind.OTHER
    }

    @Serializable
    private data class SearchResponse(val results: List<SearchResult> = emptyList())

    @Serializable
    private data class SearchResult(val record: SearchRecord? = null)

    @Serializable
    private data class SearchRecord(
        @SerialName("series_id") val seriesId: Long,
        val title: String? = null,
        val type: String? = null,
    )

    @Serializable
    private data class Series(
        @SerialName("series_id") val seriesId: Long,
        val title: String? = null,
        val type: String? = null,
        val year: JsonPrimitive? = null,
        val completed: Boolean? = null,
        val image: Image? = null,
        @SerialName("related_series") val relatedSeries: List<RelatedSeries> = emptyList(),
        val recommendations: List<Recommendation> = emptyList(),
    )

    @Serializable
    private data class RelatedSeries(
        @SerialName("relation_type") val relationType: String? = null,
        @SerialName("related_series_id") val relatedSeriesId: Long,
        @SerialName("related_series_name") val relatedSeriesName: String? = null,
    )

    @Serializable
    private data class Recommendation(
        @SerialName("series_id") val seriesId: Long,
        @SerialName("series_name") val seriesName: String? = null,
        @SerialName("series_image") val seriesImage: Image? = null,
    )

    @Serializable
    private data class Image(val url: ImageUrl? = null)

    @Serializable
    private data class ImageUrl(val original: String? = null)

    companion object {
        const val ID = "mangaupdates"
        private const val BASE_URL = "https://api.mangaupdates.com/v1"
    }
}
