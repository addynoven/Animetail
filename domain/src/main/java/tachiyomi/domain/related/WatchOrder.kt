package tachiyomi.domain.related

import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles

/**
 * Merges the entries the user's source relates (kept first, they open straight in the source) with a
 * provider's order (fills the gaps).
 *
 * @param L what the source gave, usually the app's entry model.
 */
object WatchOrder {

    sealed interface Item<out L> {
        data class Local<L>(val entry: L, val label: String?) : Item<L>

        /** [position] is the 1-based place in the provider's chain, `null` for side stories. */
        data class External(val media: RelatedMedia, val position: Int?) : Item<Nothing>
    }

    data class Merged<L>(
        val chain: List<Item<L>>,
        val sideStories: List<Item.External>,
        /** Adaptations and sources: always visible, a row of their own below the chain. */
        val adaptations: List<Item.External> = emptyList(),
    ) {
        /**
         * A chain that only holds "you are here" says nothing about the order: a standalone title shows
         * no Watch order at all, unless it has adaptations.
         */
        val hasOrder: Boolean
            get() = sideStories.isNotEmpty() || adaptations.isNotEmpty() ||
                chain.any { it !is Item.External || it.media.kind != RelatedKind.CURRENT }
    }

    /**
     * @param local the source's relations as (entry, group label like "Sequel") pairs, titles from [titleOf].
     * The ones the provider does not know come first, the others replace the provider's item so a tap opens
     * the source's entry.
     */
    fun <L> merge(
        local: List<Pair<L, String?>>,
        titles: RelatedTitles,
        titleOf: (L) -> String,
    ): Merged<L> {
        val replaced = mutableSetOf<L>()
        val chain = titles.chain.mapIndexed { index, media ->
            val match = if (media.kind == RelatedKind.CURRENT) {
                null
            } else {
                local.firstOrNull { (entry, _) -> TitleMatcher.isSameTitle(titleOf(entry), media.title) }
            }
            if (match != null) {
                replaced += match.first
                Item.Local(match.first, match.second)
            } else {
                Item.External(media, index + 1)
            }
        }
        val kept = local.filter { it.first !in replaced }.map { Item.Local(it.first, it.second) }

        val sideStories = titles.sideStories
            .filter { side -> local.none { TitleMatcher.isSameTitle(titleOf(it.first), side.title) } }
            .map { Item.External(it, position = null) }
        val adaptations = titles.adaptations.map { Item.External(it, position = null) }
        return Merged(chain = kept + chain, sideStories = sideStories, adaptations = adaptations)
    }

    /**
     * One recommendation row: the source's own first, then the provider's, no title twice, capped.
     */
    fun <L> recommendations(
        local: List<L>,
        titles: RelatedTitles,
        titleOf: (L) -> String,
        limit: Int = 12,
    ): List<Item<L>> {
        val localItems = local.map { Item.Local(it, null) }
        val external = titles.recommendations
            .filter { media -> local.none { TitleMatcher.isSameTitle(titleOf(it), media.title) } }
            .map { Item.External(it, position = null) }
        return (localItems + external).take(limit)
    }
}
