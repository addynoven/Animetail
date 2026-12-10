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

    private val ANIME_FORMATS = setOf("TV", "TV_SHORT", "MOVIE", "SPECIAL", "OVA", "ONA", "MUSIC", "ANIME")

    /** Whether a media [format] (AniList spelling, or the pseudo format `ANIME`) is an anime format. */
    fun isAnimeFormat(format: String?): Boolean = format?.uppercase() in ANIME_FORMATS

    /**
     * How a work of kind [other] that is linked to the entry as an adaptation or source relates to it, or `null`
     * when both are the same kind of work (then it is an ordinary side story).
     */
    fun adaptationKind(entry: RelatedEntryType, other: RelatedEntryType): RelatedKind? = when (entry) {
        RelatedEntryType.ANIME -> if (other == RelatedEntryType.ANIME) null else RelatedKind.SOURCE
        RelatedEntryType.MANGA -> when (other) {
            RelatedEntryType.ANIME -> RelatedKind.ADAPTATION
            RelatedEntryType.NOVEL -> RelatedKind.SOURCE
            RelatedEntryType.MANGA -> null
        }
        RelatedEntryType.NOVEL -> if (other == RelatedEntryType.NOVEL) null else RelatedKind.ADAPTATION
    }
}
