package tachiyomi.domain.related.model

/**
 * Which kind of entry an AniList-style media is. AniList has two media types (ANIME, MANGA) and puts light novels
 * in MANGA with the format NOVEL, so a manga must never be matched with a novel and the other way round.
 */
object RelatedFamily {

    const val TYPE_ANIME = "ANIME"
    const val TYPE_MANGA = "MANGA"
    const val FORMAT_NOVEL = "NOVEL"

    /** The family a media with this [type] and [format] belongs to. */
    fun of(type: String?, format: String?): RelatedEntryType = when {
        type == TYPE_ANIME -> RelatedEntryType.ANIME
        format == FORMAT_NOVEL -> RelatedEntryType.NOVEL
        else -> RelatedEntryType.MANGA
    }

    /** Whether a search result with this [type] and [format] can be the entry of kind [entry]. */
    fun matches(entry: RelatedEntryType, type: String?, format: String?): Boolean = when (entry) {
        RelatedEntryType.ANIME -> type == TYPE_ANIME
        RelatedEntryType.MANGA -> type == TYPE_MANGA && format != FORMAT_NOVEL
        RelatedEntryType.NOVEL -> type == TYPE_MANGA && format == FORMAT_NOVEL
    }

    /** The media type to search with. */
    fun apiType(entry: RelatedEntryType): String = if (entry == RelatedEntryType.ANIME) TYPE_ANIME else TYPE_MANGA
}
