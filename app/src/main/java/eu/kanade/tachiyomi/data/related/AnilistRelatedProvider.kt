package eu.kanade.tachiyomi.data.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
 * Related titles from AniList: the relation graph (prequel, sequel, side story...) walked into a
 * franchise order, and the community recommendations. AniList covers anime, manga and light novels.
 *
 * Public API, no login needed. Rate limit is 90 requests a minute, the client keeps below that.
 * One request per call of [RelatedGraphApi]: the walk batches a hop into one `id_in` request, and
 * [GraphRelatedProvider] keeps an entry to 4 requests.
 */
@Inject
class AnilistRelatedProvider(
    private val network: NetworkHelper,
    private val sourcePreferences: SourcePreferences,
) : RelatedProvider {

    private val provider by lazy {
        GraphRelatedProvider(
            id = ID,
            api = AnilistApi(),
            allowAdult = { ContentWarning.NSFW in sourcePreferences.enabledContentWarnings.get() },
        )
    }

    override val id: String = ID

    override suspend fun resolve(query: RelatedQuery): String? = provider.resolve(query)

    override suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant): RelatedTitles =
        provider.fetch(externalId, query, want)

    private val json = Json { ignoreUnknownKeys = true }

    private val client by lazy {
        network.client.newBuilder()
            .rateLimit(permits = 80, period = 1.minutes)
            .withRelatedTimeouts()
            .build()
    }

    private inner class AnilistApi : RelatedGraphApi {

        override suspend fun search(query: RelatedQuery): List<GraphCandidate> {
            val data = request(
                SEARCH_QUERY,
                buildJsonObject {
                    put("search", query.title)
                    put("type", query.type.toApiType())
                },
            ).data?.page?.media.orEmpty()
            return data
                .filter { it.matchesFamily(query.type) }
                .map { GraphCandidate(it.id.toString(), it.allTitles()) }
        }

        override suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode> {
            val numeric = ids.mapNotNull { it.toIntOrNull() }
            if (numeric.isEmpty()) return emptyList()
            val media = request(
                NODES_QUERY,
                buildJsonObject {
                    put("ids", JsonArray(numeric.map { JsonPrimitive(it) }))
                    put("perPage", numeric.size)
                    put("withRecommendations", withRecommendations)
                },
            ).data?.page?.media.orEmpty()
            return media.map { it.toNode() }
        }
    }

    private fun Media.toNode(): GraphNode {
        val family = familyOf(this)
        val adaptations = mutableListOf<RelatedMedia>()
        val edges = relations?.edges.orEmpty().mapNotNull { edge ->
            val node = edge.node ?: return@mapNotNull null
            // An anime made from a novel, a manga behind an anime: another media type, so not part of the order.
            if (edge.relationType == "ADAPTATION" || edge.relationType == "SOURCE") {
                RelatedFamily.adaptationKind(family, familyOf(node))?.let { kind ->
                    adaptations += node.toRelated(kind)
                    return@mapNotNull null
                }
            }
            val kind = edge.relationType.toKind() ?: return@mapNotNull null
            if (familyOf(node) != family) return@mapNotNull null
            RelationEdge(kind, node.toRelated(kind))
        }
        return GraphNode(
            media = toRelated(RelatedKind.CURRENT),
            edges = edges,
            recommendations = recommendations?.nodes.orEmpty()
                .mapNotNull { it.mediaRecommendation }
                .filter { familyOf(it) == family }
                .map { it.toRelated(RelatedKind.RECOMMENDATION) },
            adaptations = adaptations.sortedBy { it.year ?: Int.MAX_VALUE },
            finished = when (status) {
                "FINISHED" -> true
                "RELEASING", "NOT_YET_RELEASED", "HIATUS" -> false
                else -> null
            },
        )
    }

    private fun familyOf(media: Media): RelatedEntryType = RelatedFamily.of(media.type, media.format)

    private suspend fun request(query: String, variables: JsonObject): Response = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString()
        val request = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).awaitSuccess().use { json.decodeFromString<Response>(it.body.string()) }
    }

    private fun Media.matchesFamily(type: RelatedEntryType): Boolean = RelatedFamily.matches(type, this.type, format)

    private fun RelatedEntryType.toApiType() = RelatedFamily.apiType(this)

    private fun Media.allTitles(): List<String> {
        return listOfNotNull(title?.romaji, title?.english, title?.native) + synonyms.orEmpty()
    }

    private fun Media.toRelated(kind: RelatedKind) = RelatedMedia(
        providerId = ID,
        externalId = id.toString(),
        title = title?.english?.takeIf { it.isNotBlank() }
            ?: title?.romaji?.takeIf { it.isNotBlank() }
            ?: title?.native.orEmpty(),
        coverUrl = coverImage?.large,
        format = format,
        year = startDate?.year,
        score = averageScore,
        isAdult = isAdult == true,
        kind = kind,
        synonyms = allTitles(),
    )

    private fun String?.toKind(): RelatedKind? = when (this) {
        "PREQUEL" -> RelatedKind.PREQUEL

        "SEQUEL" -> RelatedKind.SEQUEL

        "PARENT" -> RelatedKind.PARENT

        "SIDE_STORY" -> RelatedKind.SIDE_STORY

        "SPIN_OFF" -> RelatedKind.SPIN_OFF

        "ALTERNATIVE" -> RelatedKind.ALTERNATIVE

        "ADAPTATION" -> RelatedKind.ADAPTATION

        "SUMMARY" -> RelatedKind.SUMMARY

        "OTHER" -> RelatedKind.OTHER

        // CHARACTER, SOURCE (see toNode), COMPILATION and CONTAINS only say "shares something with", not "belongs to".
        else -> null
    }

    @Serializable
    private data class Response(val data: Data? = null)

    @Serializable
    private data class Data(
        @SerialName("Page") val page: PageData? = null,
        @SerialName("Media") val media: Media? = null,
    )

    @Serializable
    private data class PageData(val media: List<Media>? = null)

    @Serializable
    private data class Media(
        val id: Int,
        val type: String? = null,
        val format: String? = null,
        val status: String? = null,
        val isAdult: Boolean? = null,
        val averageScore: Int? = null,
        val startDate: FuzzyDate? = null,
        val title: Title? = null,
        val synonyms: List<String>? = null,
        val coverImage: Cover? = null,
        val relations: Relations? = null,
        val recommendations: Recommendations? = null,
    )

    @Serializable
    private data class Title(val romaji: String? = null, val english: String? = null, val native: String? = null)

    @Serializable
    private data class Cover(val large: String? = null)

    @Serializable
    private data class FuzzyDate(val year: Int? = null)

    @Serializable
    private data class Relations(val edges: List<Edge>? = null)

    @Serializable
    private data class Edge(val relationType: String? = null, val node: Media? = null)

    @Serializable
    private data class Recommendations(val nodes: List<RecommendationNode>? = null)

    @Serializable
    private data class RecommendationNode(val mediaRecommendation: Media? = null)

    companion object {
        const val ID = "anilist"

        private const val MEDIA_FIELDS = """
            id type format status isAdult averageScore
            startDate { year }
            title { romaji english native }
            synonyms
            coverImage { large }
        """

        private const val SEARCH_QUERY = """
            query (${'$'}search: String, ${'$'}type: MediaType) {
              Page(perPage: 10) {
                media(search: ${'$'}search, type: ${'$'}type) { $MEDIA_FIELDS }
              }
            }
        """

        /** One request for a whole hop of the walk: nodes with their relations, and recommendations if asked. */
        private const val NODES_QUERY = """
            query (${'$'}ids: [Int], ${'$'}perPage: Int, ${'$'}withRecommendations: Boolean!) {
              Page(perPage: ${'$'}perPage) {
                media(id_in: ${'$'}ids) {
                  $MEDIA_FIELDS
                  relations { edges { relationType node { $MEDIA_FIELDS } } }
                  recommendations(sort: RATING_DESC, perPage: 25) @include(if: ${'$'}withRecommendations) {
                    nodes { mediaRecommendation { $MEDIA_FIELDS } }
                  }
                }
              }
            }
        """
    }
}
