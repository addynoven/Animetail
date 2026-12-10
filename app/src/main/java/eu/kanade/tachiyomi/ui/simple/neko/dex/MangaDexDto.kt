/*
 * Data transfer objects for the public MangaDex API, taken from Neko
 * (https://github.com/nekomangaorg/Neko), eu.kanade.tachiyomi.source.online.models.dto.{MangaDto,
 * StatisticsDto, ListDto, ChapterDto}, Apache License 2.0. Trimmed to the fields Simple mode reads.
 */
package eu.kanade.tachiyomi.ui.simple.neko.dex

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class MangaListDto(
    val limit: Int,
    val offset: Int,
    val total: Int,
    val result: String,
    val data: List<MangaDataDto>,
)

@Serializable data class MangaDto(val result: String, val data: MangaDataDto)

@Serializable
data class MangaDataDto(
    val id: String,
    val type: String,
    val attributes: MangaAttributesDto,
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
data class MangaAttributesDto(
    val title: Map<String, String?>,
    val description: JsonElement? = null,
    val originalLanguage: String = "ja",
    val contentRating: String? = null,
    val status: String? = null,
    val year: Int? = null,
)

@Serializable
data class RelationshipDto(
    val id: String,
    val type: String,
    val attributes: IncludesAttributesDto? = null,
)

@Serializable
data class IncludesAttributesDto(
    val name: String? = null,
    val fileName: String? = null,
)

@Serializable data class ListDto(val data: ListDataDto)

@Serializable
data class ListDataDto(val attributes: ListAttributesDto, val relationships: List<RelationshipDto>)

@Serializable data class ListAttributesDto(val name: String? = null)

@Serializable data class SeasonalDto(val id: String)

@Serializable
data class ChapterListDto(
    val limit: Int,
    val offset: Int,
    val total: Int,
    val data: List<ChapterDataDto>,
)

@Serializable
data class ChapterDataDto(
    val id: String,
    val attributes: ChapterAttributesDto,
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
data class ChapterAttributesDto(
    val volume: String? = null,
    val chapter: String? = null,
    val title: String? = null,
    val readableAt: String? = null,
)

@Serializable
data class StatisticResponseDto(val result: String, val statistics: Map<String, StatisticsDto>)

@Serializable
data class StatisticsDto(
    val rating: StatisticRatingDto? = null,
    val comments: StatisticCommentsDto? = null,
    val follows: Int? = null,
)

@Serializable data class StatisticRatingDto(val average: Double? = null, val bayesian: Double? = null)

@Serializable data class StatisticCommentsDto(val threadId: Int? = null, val repliesCount: Int? = null)
