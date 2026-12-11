package tachiyomi.data.cover

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata
import tachiyomi.domain.cover.repository.CoverMetadataRepository

/** Stored in the manga database for both manga and anime, keyed by entry type and id. */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class CoverMetadataRepositoryImpl(
    private val handler: MangaDatabaseHandler,
) : CoverMetadataRepository {

    override suspend fun getAll(): List<CoverMetadata> {
        return handler.awaitList {
            cover_metadataQueries.getAll { sourceType, entryId, coverKey, dominant, vibrant, titleText, ratio ->
                Row(
                    sourceType,
                    entryId,
                    coverKey,
                    dominant?.toInt(),
                    vibrant?.toInt(),
                    titleText?.toInt(),
                    ratio?.toFloat(),
                )
            }
        }.mapNotNull { row ->
            CoverEntryType.fromKey(row.sourceType)?.let {
                CoverMetadata(it, row.entryId, row.coverKey, row.dominant, row.vibrant, row.titleText, row.ratio)
            }
        }
    }

    private class Row(
        val sourceType: String,
        val entryId: Long,
        val coverKey: String?,
        val dominant: Int?,
        val vibrant: Int?,
        val titleText: Int?,
        val ratio: Float?,
    )

    override suspend fun upsert(metadata: CoverMetadata) {
        handler.await {
            cover_metadataQueries.upsert(
                sourceType = metadata.type.key,
                entryId = metadata.entryId,
                coverKey = metadata.coverKey,
                dominantColor = metadata.dominantColor?.toLong(),
                vibrantColor = metadata.vibrantColor?.toLong(),
                titleTextColor = metadata.titleTextColor?.toLong(),
                ratio = metadata.ratio?.toDouble(),
            )
        }
    }

    override suspend fun delete(type: CoverEntryType, entryId: Long) {
        handler.await { cover_metadataQueries.delete(type.key, entryId) }
    }
}
