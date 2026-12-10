package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles

class WatchOrderTest {

    private fun media(id: String, title: String, kind: RelatedKind) =
        RelatedMedia("test", id, title, kind = kind)

    private val titles = RelatedTitles(
        chain = listOf(
            media("1", "Show", RelatedKind.PREQUEL),
            media("2", "Show 2", RelatedKind.CURRENT),
            media("3", "Show 3", RelatedKind.SEQUEL),
        ),
        sideStories = listOf(
            media("4", "Show: Special", RelatedKind.SIDE_STORY),
            media("5", "Show: Movie", RelatedKind.SPIN_OFF),
        ),
        recommendations = listOf(
            media("6", "Other", RelatedKind.RECOMMENDATION),
            media("7", "Yet Another", RelatedKind.RECOMMENDATION),
        ),
    )

    @Test
    fun `the source's own relations come first and unmatched ones are kept`() {
        val merged = WatchOrder.merge(listOf("Show 3" to "Sequel", "Unknown OVA" to "Other"), titles) { it }

        merged.chain.map {
            (it as? WatchOrder.Item.Local<*>)?.entry ?: (it as WatchOrder.Item.External).media.title
        } shouldBe
            listOf("Unknown OVA", "Show", "Show 2", "Show 3")
        // The matched sequel opens in the source, the rest of the order is the provider's.
        (merged.chain[3] is WatchOrder.Item.Local<*>) shouldBe true
        (merged.chain[1] as WatchOrder.Item.External).position shouldBe 1
    }

    @Test
    fun `without source relations the provider's order is used as is`() {
        val merged = WatchOrder.merge(emptyList<Pair<String, String?>>(), titles) { it }

        merged.chain.size shouldBe 3
        merged.sideStories.size shouldBe 2
        merged.sideStories.all { it.position == null } shouldBe true
    }

    @Test
    fun `the open entry is never swapped for a source entry`() {
        val merged = WatchOrder.merge(listOf("Show 2" to "Same"), titles) { it }

        merged.chain.count { it is WatchOrder.Item.External && it.media.kind == RelatedKind.CURRENT } shouldBe 1
    }

    @Test
    fun `side stories the source already lists are not counted twice`() {
        val merged = WatchOrder.merge(listOf("Show: Special" to "Special"), titles) { it }

        merged.sideStories.map { it.media.externalId } shouldBe listOf("5")
    }

    @Test
    fun `recommendations merge into one capped row without duplicates`() {
        val row = WatchOrder.recommendations(listOf("Other", "Local pick"), titles, { it }, limit = 3)

        row.size shouldBe 3
        (row[0] as WatchOrder.Item.Local).entry shouldBe "Other"
        (row[2] as WatchOrder.Item.External).media.title shouldBe "Yet Another"
    }

    @Test
    fun `a title with no order shows no watch order, even when the source has no relations either`() {
        val standalone = RelatedTitles(recommendations = titles.recommendations)

        WatchOrder.merge(emptyList<Pair<String, String?>>(), standalone) { it }.hasOrder shouldBe false
    }

    @Test
    fun `a chain that only holds you are here is not an order`() {
        val onlyCurrent = RelatedTitles(chain = listOf(media("2", "Show 2", RelatedKind.CURRENT)))

        WatchOrder.merge(emptyList<Pair<String, String?>>(), onlyCurrent) { it }.hasOrder shouldBe false
    }

    @Test
    fun `an order, side stories, or a relation of the source each make a watch order`() {
        WatchOrder.merge(emptyList<Pair<String, String?>>(), titles) { it }.hasOrder shouldBe true
        val sideOnly = RelatedTitles(sideStories = titles.sideStories)
        WatchOrder.merge(emptyList<Pair<String, String?>>(), sideOnly) { it }.hasOrder shouldBe true
        WatchOrder.merge(listOf("Show 3" to "Sequel"), RelatedTitles.EMPTY) { it }.hasOrder shouldBe true
    }
}
