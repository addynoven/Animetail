package eu.kanade.tachiyomi.data.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/**
 * Related titles from Kitsu (`kitsu.io/api/edge`, JSON:API), the third provider: relations walked into an order
 * and adaptations, with covers. Kitsu has no recommendations endpoint. See `docs/related-providers.md`.
 *
 * One request per node (`media-relationships` with the destination included), a node with more than a page of
 * relations costs a few more. The rate limit is not documented, the client keeps to 30 a minute.
 */
@Inject
class KitsuRelatedProvider(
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

    override suspend fun resolve(query: RelatedQuery): String? = provider(query).resolve(query)

    override suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant): RelatedTitles =
        provider(query).fetch(externalId, query, want)

    private fun provider(query: RelatedQuery) = GraphRelatedProvider(
        id = ID,
        api = KitsuApi(query.type),
        allowAdult = { ContentWarning.NSFW in sourcePreferences.enabledContentWarnings.get() },
    )

    private inner class KitsuApi(private val type: RelatedEntryType) : RelatedGraphApi {

        private val path = if (type == RelatedEntryType.ANIME) "anime" else "manga"

        override suspend fun search(query: RelatedQuery): List<GraphCandidate> {
            val url = "$BASE_URL/$path".toHttpUrl().newBuilder()
                .addQueryParameter("filter[text]", query.title)
                .apply { if (type == RelatedEntryType.NOVEL) addQueryParameter("filter[subtype]", "novel") }
                .addQueryParameter("page[limit]", "10")
                .addQueryParameter("fields[$path]", "canonicalTitle,titles,abbreviatedTitles,subtype")
                .build()
            val document = get(url.toString()) ?: return emptyList()
            return document.data
                .filter { familyOf(path, it.attributes.subtype) == type }
                .map { GraphCandidate(it.id, it.attributes.allTitles()) }
        }

        override suspend fun nodes(ids: List<String>, withRecommendations: Boolean): List<GraphNode> {
            return ids.mapNotNull { id ->
                val rows = mutableListOf<Resource>()
                val included = mutableMapOf<Pair<String, String>, Resource>()
                var next: String? = relationshipsUrl(id)
                var pages = 0
                while (next != null && pages < MAX_PAGES) {
                    val document = get(next) ?: return@mapNotNull if (pages == 0) null else break
                    rows += document.data
                    document.included.forEach { included[it.type to it.id] = it }
                    next = document.links?.next
                    pages++
                }

                val adaptations = mutableListOf<RelatedMedia>()
                val edges = rows.mapNotNull { row ->
                    val destination = row.relationships?.destination?.data ?: return@mapNotNull null
                    val resource = included[destination.type to destination.id] ?: return@mapNotNull null
                    val neighborFamily = familyOf(destination.type, resource.attributes.subtype)
                    val role = row.attributes.role
                    if (role == "adaptation") {
                        RelatedFamily.adaptationKind(type, neighborFamily)?.let { kind ->
                            adaptations += resource.toRelated(kind)
                            return@mapNotNull null
                        }
                    }
                    val kind = role.toKind() ?: return@mapNotNull null
                    if (neighborFamily != type) return@mapNotNull null
                    RelationEdge(kind, resource.toRelated(kind))
                }
                GraphNode(
                    media = RelatedMedia(ID, id, title = "", kind = RelatedKind.CURRENT),
                    edges = edges,
                    adaptations = adaptations.sortedBy { it.year ?: Int.MAX_VALUE },
                )
            }
        }

        private fun relationshipsUrl(id: String): String =
            "$BASE_URL/$path/$id/media-relationships".toHttpUrl().newBuilder()
                .addQueryParameter("include", "destination")
                .addQueryParameter("page[limit]", "20")
                .addQueryParameter("fields[anime]", MEDIA_FIELDS)
                .addQueryParameter("fields[manga]", MEDIA_FIELDS)
                .build()
                .toString()

        private suspend fun get(url: String): Document? = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.api+json")
                .build()
            client.getBodyOrNull(request)?.let { json.decodeFromString<Document>(it) }
        }
    }

    private fun familyOf(mediaType: String, subtype: String?): RelatedEntryType = when {
        mediaType == "anime" -> RelatedEntryType.ANIME
        subtype.equals("novel", ignoreCase = true) -> RelatedEntryType.NOVEL
        else -> RelatedEntryType.MANGA
    }

    private fun Resource.toRelated(kind: RelatedKind) = RelatedMedia(
        providerId = ID,
        externalId = id,
        title = attributes.canonicalTitle.orEmpty(),
        coverUrl = attributes.posterImage?.let { it.large ?: it.medium ?: it.original },
        format = formatOf(type, attributes.subtype),
        year = attributes.startDate?.take(4)?.toIntOrNull(),
        score = null,
        isAdult = attributes.nsfw == true,
        kind = kind,
        synonyms = attributes.allTitles(),
    )

    /** Kitsu's subtype in AniList's spelling, which the cards and the tap routing use. */
    private fun formatOf(mediaType: String, subtype: String?): String? {
        val upper = subtype?.uppercase()
        return when {
            mediaType == "anime" -> upper ?: "ANIME"
            upper == "NOVEL" -> "NOVEL"
            upper == "ONESHOT" -> "ONE_SHOT"
            else -> "MANGA"
        }
    }

    private fun String?.toKind(): RelatedKind? = when (this) {
        "prequel" -> RelatedKind.PREQUEL
        "sequel" -> RelatedKind.SEQUEL
        "parent_story", "full_story" -> RelatedKind.PARENT
        "side_story" -> RelatedKind.SIDE_STORY
        "spinoff" -> RelatedKind.SPIN_OFF
        "alternative_setting", "alternative_version" -> RelatedKind.ALTERNATIVE
        "adaptation" -> RelatedKind.ADAPTATION
        "summary" -> RelatedKind.SUMMARY
        "other" -> RelatedKind.OTHER
        else -> null
    }

    @Serializable
    private data class Document(
        val data: List<Resource> = emptyList(),
        val included: List<Resource> = emptyList(),
        val links: Links? = null,
    )

    @Serializable
    private data class Links(val next: String? = null)

    @Serializable
    private data class Resource(
        val id: String,
        val type: String = "",
        val attributes: Attributes = Attributes(),
        val relationships: Relationships? = null,
    )

    @Serializable
    private data class Attributes(
        val role: String? = null,
        val canonicalTitle: String? = null,
        val titles: Map<String, String?>? = null,
        val abbreviatedTitles: List<String>? = null,
        val subtype: String? = null,
        val startDate: String? = null,
        val nsfw: Boolean? = null,
        val posterImage: Poster? = null,
    ) {
        fun allTitles(): List<String> =
            listOfNotNull(canonicalTitle) + titles.orEmpty().values.filterNotNull() + abbreviatedTitles.orEmpty()
    }

    @Serializable
    private data class Poster(val large: String? = null, val medium: String? = null, val original: String? = null)

    @Serializable
    private data class Relationships(val destination: Destination? = null)

    @Serializable
    private data class Destination(val data: Reference? = null)

    @Serializable
    private data class Reference(val id: String, val type: String)

    companion object {
        const val ID = "kitsu"
        private const val BASE_URL = "https://kitsu.io/api/edge"
        private const val MEDIA_FIELDS = "canonicalTitle,titles,subtype,startDate,nsfw,posterImage"

        /** 20 relations a page: a few pages cover every franchise, more is not worth the requests. */
        private const val MAX_PAGES = 3
    }
}
