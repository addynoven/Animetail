package tachiyomi.domain.related

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles
import kotlin.time.Duration.Companion.days

class RelatedCachePolicyTest {

    private val order = RelatedTitles(
        chain = listOf(
            RelatedMedia("p", "1", "A", kind = RelatedKind.CURRENT),
            RelatedMedia("p", "2", "B", kind = RelatedKind.SEQUEL),
        ),
    )

    @Test
    fun `finished and standalone is thirty days`() {
        RelatedCachePolicy.ttlMillis(RelatedTitles(finished = true)) shouldBe 30.days.inWholeMilliseconds
    }

    @Test
    fun `airing or not yet released is three days, standalone or not`() {
        RelatedCachePolicy.ttlMillis(RelatedTitles(finished = false)) shouldBe 3.days.inWholeMilliseconds
        RelatedCachePolicy.ttlMillis(order.copy(finished = false)) shouldBe 3.days.inWholeMilliseconds
    }

    @Test
    fun `a franchise or an unknown status is a week`() {
        RelatedCachePolicy.ttlMillis(order.copy(finished = true)) shouldBe 7.days.inWholeMilliseconds
        RelatedCachePolicy.ttlMillis(RelatedTitles()) shouldBe 7.days.inWholeMilliseconds
    }
}
