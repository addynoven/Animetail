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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mihon.domain.extension.model.ContentWarning
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.related.FranchiseOrder
import tachiyomi.domain.related.RelationEdge
import tachiyomi.domain.related.TitleMatcher
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.service.RelatedProvider
import kotlin.time.Duration.Companion.minutes

/**
 * Related titles from AniList: the relation graph (prequel, sequel, side story...) walked into a
 * franchise order, and the community recommendations. AniList covers anime, manga and light novels.
 *
 * Public API, no login needed. Rate limit is 90 requests a minute, the client keeps below that.
 */
@Inject
class AnilistRelatedProvider(
    private val network: NetworkHelper,
    private val sourcePreferences: SourcePreferences,
) : RelatedProvider {

    override val id: String = ID

    private val json = Json { ignoreUnknownKeys = true }

    private val client by lazy {
        network.client.newBuilder()
            .rateLimit(permits = 80, period = 1.minutes)
            .build()
    }

    override suspend fun resolve(query: RelatedQuery): String? {
        val type = query.type.toApiType()
        val data = request(
            SEARCH_QUERY,
            buildJsonObject {
                put("search", query.title)
                put("type", type)
            },
        ).data?.page?.media.orEmpty()

        val candidates = data
            .filter { it.matchesFamily(query.type) }
            .map { media -> TitleMatcher.Candidate(media, media.allTitles()) }
        return TitleMatcher.bestMatch(query.allTitles, candidates)?.id?.toString()
    }

    override suspend fun fetch(externalId: String, query: RelatedQuery): RelatedTitles {
        val rootId = externalId.toIntOrNull() ?: return RelatedTitles.EMPTY
        val allowAdult = ContentWarning.NSFW in sourcePreferences.enabledContentWarnings.get()

        // Each node is requested once. Only the entry's own node asks for recommendations.
        val nodes = mutableMapOf<Int, Media>()
        suspend fun node(id: Int): Media? {
            nodes[id]?.let { return it }
            val media = request(
                MEDIA_QUERY,
                buildJsonObject {
                    put("id", id)
                    put("withRecommendations", id == rootId)
                },
            ).data?.media ?: return null
            nodes[id] = media
            return media
        }

        val rootNode = node(rootId) ?: return RelatedTitles.EMPTY
        val root = rootNode.toRelated(RelatedKind.CURRENT)

        val franchise = FranchiseOrder.walk(root) { current ->
            node(current.externalId.toInt())?.relations?.edges.orEmpty()
                .mapNotNull { edge ->
                    val kind = edge.relationType.toKind() ?: return@mapNotNull null
                    val media = edge.node ?: return@mapNotNull null
                    if (!media.matchesFamily(query.type)) return@mapNotNull null
                    RelationEdge(kind, media.toRelated(kind))
                }
        }

        val recommendations = rootNode.recommendations?.nodes.orEmpty()
            .mapNotNull { it.mediaRecommendation }
            .filter { it.matchesFamily(query.type) }
            .map { it.toRelated(RelatedKind.RECOMMENDATION) }
            .distinctBy { it.externalId }
            .take(MAX_RECOMMENDATIONS)

        return RelatedTitles(
            chain = franchise.chain.filterAdult(allowAdult),
            sideStories = franchise.sideStories.filterAdult(allowAdult),
            recommendations = recommendations.filterAdult(allowAdult),
        )
    }

    private fun List<RelatedMedia>.filterAdult(allowAdult: Boolean) =
        if (allowAdult) this else filter { !it.isAdult || it.kind == RelatedKind.CURRENT }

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

    private fun Media.matchesFamily(type: RelatedEntryType): Boolean = when (type) {
        RelatedEntryType.ANIME -> this.type == "ANIME"
        RelatedEntryType.MANGA -> this.type == "MANGA" && format != "NOVEL"
        RelatedEntryType.NOVEL -> this.type == "MANGA" && format == "NOVEL"
    }

    private fun RelatedEntryType.toApiType() = if (this == RelatedEntryType.ANIME) "ANIME" else "MANGA"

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

        // CHARACTER, SOURCE, COMPILATION and CONTAINS only say "shares something with", not "belongs to".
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
        private const val MAX_RECOMMENDATIONS = 12

        private const val MEDIA_FIELDS = """
            id type format isAdult averageScore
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

        private const val MEDIA_QUERY = """
            query (${'$'}id: Int, ${'$'}withRecommendations: Boolean!) {
              Media(id: ${'$'}id) {
                $MEDIA_FIELDS
                relations { edges { relationType node { $MEDIA_FIELDS } } }
                recommendations(sort: RATING_DESC, perPage: 25) @include(if: ${'$'}withRecommendations) {
                  nodes { mediaRecommendation { $MEDIA_FIELDS } }
                }
              }
            }
        """
    }
}
