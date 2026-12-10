package eu.kanade.domain.ui.model

/** One title in Simple's search results, with where it came from. */
data class SimpleHit<T>(
    val kind: ContentKind,
    val sourceName: String,
    val title: String,
    val entry: T,
)

/**
 * Merges per-source result lists into one list. Sources are given in priority order. Results are taken
 * round-robin so one source with many hits doesn't bury the others, and a title that two sources both
 * have is shown once, from the higher-priority source.
 */
fun <T> mergeSimpleHits(perSource: List<List<SimpleHit<T>>>): List<SimpleHit<T>> {
    val merged = ArrayList<SimpleHit<T>>()
    val seen = HashSet<Pair<ContentKind, String>>()
    val longest = perSource.maxOfOrNull { it.size } ?: 0
    for (index in 0 until longest) {
        for (hits in perSource) {
            val hit = hits.getOrNull(index) ?: continue
            if (seen.add(hit.kind to normalizeTitle(hit.title))) merged.add(hit)
        }
    }
    return merged
}

internal fun normalizeTitle(title: String): String =
    title.lowercase().filter { it.isLetterOrDigit() }

/** Which content kinds a source of type [isNovel]/[isVideo] belongs to, for deciding what to search. */
fun kindOf(isVideo: Boolean, isNovel: Boolean): ContentKind = when {
    isVideo -> ContentKind.ANIME
    isNovel -> ContentKind.NOVELS
    else -> ContentKind.MANGA
}
