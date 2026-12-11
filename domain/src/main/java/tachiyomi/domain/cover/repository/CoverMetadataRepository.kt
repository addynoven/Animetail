package tachiyomi.domain.cover.repository

import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata

interface CoverMetadataRepository {

    suspend fun getAll(): List<CoverMetadata>

    suspend fun upsert(metadata: CoverMetadata)

    suspend fun delete(type: CoverEntryType, entryId: Long)
}
