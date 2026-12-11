package tachiyomi.domain.cover.model

enum class CoverEntryType(val key: String) {
    MANGA("manga"),
    ANIME("anime"),
    ;

    companion object {
        fun fromKey(key: String): CoverEntryType? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Colors and aspect ratio extracted once from an entry's cover image. Colors are ARGB ints.
 *
 * [coverKey] identifies the image the values were computed from (thumbnail url or custom cover stamp), so a
 * changed cover is recomputed instead of keeping stale colors.
 */
data class CoverMetadata(
    val type: CoverEntryType,
    val entryId: Long,
    val coverKey: String? = null,
    val dominantColor: Int? = null,
    val vibrantColor: Int? = null,
    val titleTextColor: Int? = null,
    val ratio: Float? = null,
) {
    /** True when this record was computed from [key], or has no key to compare against. */
    fun matches(key: String?): Boolean = coverKey == null || key == null || coverKey == key
}
