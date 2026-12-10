package tachiyomi.domain.related

import java.text.Normalizer

/**
 * Decides whether a title from a service is the entry the user has open. A wrong match shows a
 * wrong franchise, so this is strict: numbers (seasons, parts) have to agree, and anything that is
 * not an exact normalized match has to be very close.
 */
object TitleMatcher {

    /** "Dragon Ball Z" against "Dragon Ball" scores 0.91, and must not match. */
    const val DEFAULT_THRESHOLD = 0.92

    class Candidate<T>(val item: T, val titles: List<String>)

    /** The best candidate for any of [queryTitles], or `null` when nothing is a confident match. */
    fun <T> bestMatch(
        queryTitles: List<String>,
        candidates: List<Candidate<T>>,
        threshold: Double = DEFAULT_THRESHOLD,
    ): T? {
        var best: T? = null
        var bestScore = 0.0
        for (candidate in candidates) {
            val score = score(queryTitles, candidate.titles)
            // Strictly greater: on a tie the earlier candidate wins, and services list the most relevant first.
            if (score > bestScore) {
                best = candidate.item
                bestScore = score
            }
        }
        return best.takeIf { bestScore >= threshold }
    }

    /** The best similarity between any title of [a] and any title of [b], 0.0 to 1.0. */
    fun score(a: List<String>, b: List<String>): Double {
        var best = 0.0
        for (x in a) {
            for (y in b) {
                best = maxOf(best, similarity(x, y))
                if (best == 1.0) return best
            }
        }
        return best
    }

    fun isSameTitle(a: String, b: String): Boolean {
        val na = normalize(a)
        return na.isNotEmpty() && na == normalize(b)
    }

    /** 1.0 for the same normalized title, 0.0 when the season/part numbers differ, else a bigram similarity. */
    fun similarity(a: String, b: String): Double {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.isEmpty() || nb.isEmpty()) return 0.0
        if (na == nb) return 1.0
        if (numbers(na) != numbers(nb)) return 0.0
        return dice(na, nb)
    }

    /** Lower case, no accents, no punctuation, single spaces. Letters of any script are kept. */
    fun normalize(title: String): String {
        val decomposed = Normalizer.normalize(title, Normalizer.Form.NFKD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            when {
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
                ch.isLetterOrDigit() -> sb.append(ch.lowercaseChar())
                else -> sb.append(' ')
            }
        }
        return sb.toString().trim().replace(WHITESPACE, " ")
    }

    /**
     * The season/part numbers in a normalized title: "2", "2nd" and "ii" all give 2. The number 1 is
     * ignored, "Title" and "Title Season 1" are the same show.
     */
    internal fun numbers(normalized: String): Set<Int> {
        val result = mutableSetOf<Int>()
        for (token in normalized.split(' ')) {
            val digits = ORDINAL.matchEntire(token)?.groupValues?.get(1)?.toIntOrNull()
                ?: token.toIntOrNull()
                ?: ROMAN[token]
            if (digits != null && digits != 1) result += digits
        }
        return result
    }

    private fun dice(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return 0.0
        val bigramsA = bigrams(a)
        val bigramsB = bigrams(b).toMutableList()
        var overlap = 0
        for (bigram in bigramsA) {
            if (bigramsB.remove(bigram)) overlap++
        }
        return 2.0 * overlap / (bigramsA.size + bigrams(b).size)
    }

    private fun bigrams(s: String): List<String> = (0 until s.length - 1).map { s.substring(it, it + 2) }

    private val WHITESPACE = Regex("\\s+")
    private val ORDINAL = Regex("(\\d+)(?:st|nd|rd|th)")
    private val ROMAN = mapOf(
        "ii" to 2,
        "iii" to 3,
        "iv" to 4,
        "v" to 5,
        "vi" to 6,
        "vii" to 7,
        "viii" to 8,
        "ix" to 9,
        "x" to 10,
    )
}
