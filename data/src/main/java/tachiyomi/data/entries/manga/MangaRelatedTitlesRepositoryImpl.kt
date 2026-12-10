package tachiyomi.data.entries.manga

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.repository.MangaRelatedTitlesRepository
import tachiyomi.domain.related.service.ResolvedId

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class MangaRelatedTitlesRepositoryImpl(
    private val handler: MangaDatabaseHandler,
) : MangaRelatedTitlesRepository {

    override fun subscribe(mangaId: Long): Flow<RelatedTitles> {
        return handler
            .subscribeToList {
                manga_related_titlesQueries.getTitles(mangaId) {
                        section,
                        providerId,
                        externalId,
                        title,
                        coverUrl,
                        format,
                        year,
                        score,
                        isAdult,
                        kind,
                    ->
                    section to RelatedMedia(
                        providerId = providerId,
                        externalId = externalId,
                        title = title,
                        coverUrl = coverUrl,
                        format = format,
                        year = year?.toInt(),
                        score = score?.toInt(),
                        isAdult = isAdult != 0L,
                        kind = runCatching { RelatedKind.valueOf(kind) }.getOrDefault(RelatedKind.OTHER),
                    )
                }
            }
            .map { rows ->
                val bySection = rows.groupBy({ it.first }, { it.second })
                RelatedTitles(
                    chain = bySection[SECTION_CHAIN].orEmpty(),
                    sideStories = bySection[SECTION_SIDE].orEmpty(),
                    recommendations = bySection[SECTION_RECOMMENDATION].orEmpty(),
                    adaptations = bySection[SECTION_ADAPTATION].orEmpty(),
                )
            }
    }

    override suspend fun getExpiresAt(entryId: Long): Long? {
        return handler.awaitOneOrNull { manga_related_titlesQueries.getExpiresAt(entryId) }
    }

    override suspend fun read(entryId: Long): RelatedTitles {
        return subscribe(entryId).first()
    }

    override suspend fun replace(entryId: Long, titles: RelatedTitles, fetchedAt: Long, expiresAt: Long) {
        val mangaId = entryId
        handler.await(inTransaction = true) {
            manga_related_titlesQueries.deleteTitles(mangaId)
            listOf(
                SECTION_CHAIN to titles.chain,
                SECTION_SIDE to titles.sideStories,
                SECTION_RECOMMENDATION to titles.recommendations,
                SECTION_ADAPTATION to titles.adaptations,
            ).forEach { (section, items) ->
                items.forEachIndexed { index, media ->
                    manga_related_titlesQueries.insertTitle(
                        mangaId = mangaId,
                        section = section,
                        sortOrder = index.toLong(),
                        providerId = media.providerId,
                        externalId = media.externalId,
                        title = media.title,
                        coverUrl = media.coverUrl,
                        format = media.format,
                        year = media.year?.toLong(),
                        score = media.score?.toLong(),
                        isAdult = if (media.isAdult) 1L else 0L,
                        kind = media.kind.name,
                    )
                }
            }
            manga_related_titlesQueries.putFetched(mangaId, fetchedAt, expiresAt)
        }
    }

    override suspend fun get(entryId: Long, providerId: String): ResolvedId? {
        return handler.awaitOneOrNull {
            manga_related_titlesQueries.getResolvedId(entryId, providerId) { externalId, resolvedAt ->
                ResolvedId(externalId, resolvedAt)
            }
        }
    }

    override suspend fun put(entryId: Long, providerId: String, externalId: String?, resolvedAt: Long) {
        handler.await { manga_related_titlesQueries.putResolvedId(entryId, providerId, externalId, resolvedAt) }
    }

    private companion object {
        const val SECTION_CHAIN = "chain"
        const val SECTION_SIDE = "side"
        const val SECTION_RECOMMENDATION = "recommendation"
        const val SECTION_ADAPTATION = "adaptation"
    }
}
