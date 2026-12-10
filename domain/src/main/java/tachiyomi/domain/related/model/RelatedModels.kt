package tachiyomi.domain.related.model

enum class RelatedEntryType { ANIME, MANGA, NOVEL }

/** How a related title relates to the entry that is open. */
enum class RelatedKind {
    /** The open entry itself, the "you are here" marker inside the order. */
    CURRENT,
    PREQUEL,
    SEQUEL,
    PARENT,
    SIDE_STORY,
    SPIN_OFF,
    ALTERNATIVE,
    /** An anime or manga made from this work (this work is the original). */
    ADAPTATION,

    /** The work this one is based on (a manga or novel behind an anime). */
    SOURCE,
    SUMMARY,
    OTHER,
    RECOMMENDATION,
}

/** A title that comes from a [tachiyomi.domain.related.service.RelatedProvider], not from the user's sources. */
data class RelatedMedia(
    val providerId: String,
    val externalId: String,
    val title: String,
    val coverUrl: String? = null,
    val format: String? = null,
    val year: Int? = null,
    /** 0 to 100. */
    val score: Int? = null,
    val isAdult: Boolean = false,
    val kind: RelatedKind,
    /** Other names of the title. Used for matching only, never stored. */
    val synonyms: List<String> = emptyList(),
) {
    /** Whether this is an anime, judged by [format]. Decides which global search a tap opens. */
    val isAnime: Boolean
        get() = RelatedFamily.isAnimeFormat(format)
}

/**
 * What the providers know about one entry.
 *
 * @property chain The main line in reading order: prequels, [RelatedKind.CURRENT], sequels.
 * @property sideStories Everything else that belongs to the franchise (side stories, spin-offs,
 * alternatives, summaries...). The UI collapses these but must always show how many there are.
 */
data class RelatedTitles(
    val chain: List<RelatedMedia> = emptyList(),
    val sideStories: List<RelatedMedia> = emptyList(),
    val recommendations: List<RelatedMedia> = emptyList(),
    /**
     * Cross-media works: the adaptations of the entry ([RelatedKind.ADAPTATION]) or what it is based on
     * ([RelatedKind.SOURCE]). Always visible, part of the order section but not of the chain.
     */
    val adaptations: List<RelatedMedia> = emptyList(),
    /**
     * Whether the provider says the title is finished (no more seasons are expected soon). `null` when the
     * provider did not say. Only used to decide how long the answer may be cached, never stored.
     */
    val finished: Boolean? = null,
) {
    /** A chain that only holds the entry itself says nothing about the order. */
    val hasOrder: Boolean
        get() = chain.any { it.kind != RelatedKind.CURRENT } || sideStories.isNotEmpty()

    /**
     * The order section is shown for a chain or side stories, and also for adaptations alone: a light novel with
     * only an anime adaptation has no prequel or sequel but still tells where it was adapted.
     */
    val showsOrderSection: Boolean
        get() = hasOrder || adaptations.isNotEmpty()

    val isEmpty: Boolean
        get() = !showsOrderSection && recommendations.isEmpty()

    companion object {
        val EMPTY = RelatedTitles()
    }
}

/** Which sections of [RelatedTitles] the caller still needs, so a provider skips the requests for the rest. */
data class RelatedWant(
    val order: Boolean = true,
    val recommendations: Boolean = true,
) {
    val any: Boolean
        get() = order || recommendations

    companion object {
        val ALL = RelatedWant()
    }
}

/** What a provider needs to find an entry. */
data class RelatedQuery(
    val entryId: Long,
    val type: RelatedEntryType,
    val title: String,
    val alternativeTitles: List<String> = emptyList(),
    /** Remote ids the user's trackers already hold, keyed by provider id. Exact, so preferred over searching. */
    val trackerIds: Map<String, String> = emptyMap(),
    /** The entry's own cover, for the "you are here" card when the provider has none. */
    val coverUrl: String? = null,
) {
    val allTitles: List<String>
        get() = (listOf(title) + alternativeTitles).filter { it.isNotBlank() }.distinct()
}
