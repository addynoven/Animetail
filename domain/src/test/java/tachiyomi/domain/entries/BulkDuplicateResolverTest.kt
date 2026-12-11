package tachiyomi.domain.entries

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class BulkDuplicateResolverTest {

    private val entries = listOf("a", "b", "c", "d", "e")
    private val duplicates = setOf("b", "d")
    private val hasDuplicate: suspend (String) -> Boolean = { it in duplicates }

    @Test
    fun `finds the first duplicate from the start`() = runTest {
        BulkDuplicateResolver.findNextDuplicate(entries, 0, hasDuplicate) shouldBe 1
    }

    @Test
    fun `finds the next duplicate after a given index`() = runTest {
        BulkDuplicateResolver.findNextDuplicate(entries, 2, hasDuplicate) shouldBe 3
    }

    @Test
    fun `returns null when no duplicate is left`() = runTest {
        BulkDuplicateResolver.findNextDuplicate(entries, 4, hasDuplicate) shouldBe null
        BulkDuplicateResolver.findNextDuplicate(listOf("a", "c"), 0, hasDuplicate) shouldBe null
        BulkDuplicateResolver.findNextDuplicate(emptyList(), 0, hasDuplicate) shouldBe null
    }

    @Test
    fun `allow it keeps the entry and moves on`() = runTest {
        BulkDuplicateResolver.resolve(BulkDuplicateChoice.AllowIt, entries, 1, hasDuplicate) shouldBe
            BulkDuplicateStep.Continue(entries, 2)
    }

    @Test
    fun `skip it removes the entry and looks at the same index again`() = runTest {
        BulkDuplicateResolver.resolve(BulkDuplicateChoice.SkipIt, entries, 1, hasDuplicate) shouldBe
            BulkDuplicateStep.Continue(listOf("a", "c", "d", "e"), 1)
    }

    @Test
    fun `allow all adds everything`() = runTest {
        BulkDuplicateResolver.resolve(BulkDuplicateChoice.AllowAll, entries, 1, hasDuplicate) shouldBe
            BulkDuplicateStep.Add(entries)
    }

    @Test
    fun `skip all drops the remaining duplicates only`() = runTest {
        BulkDuplicateResolver.resolve(BulkDuplicateChoice.SkipAll, entries, 1, hasDuplicate) shouldBe
            BulkDuplicateStep.Add(listOf("a", "c", "e"))
    }

    @Test
    fun `skip all keeps duplicates that were allowed earlier`() = runTest {
        // "b" was allowed, the walk stopped on "d"
        BulkDuplicateResolver.resolve(BulkDuplicateChoice.SkipAll, entries, 3, hasDuplicate) shouldBe
            BulkDuplicateStep.Add(listOf("a", "b", "c", "e"))
    }

    @Test
    fun `cancel stops without adding`() = runTest {
        BulkDuplicateResolver.resolve(BulkDuplicateChoice.Cancel, entries, 1, hasDuplicate) shouldBe
            BulkDuplicateStep.Stop
    }

    @Test
    fun `skipping every duplicate in turn leaves the others`() = runTest {
        var list = entries
        var start = 0
        while (true) {
            val index = BulkDuplicateResolver.findNextDuplicate(list, start, hasDuplicate) ?: break
            val step = BulkDuplicateResolver.resolve(BulkDuplicateChoice.SkipIt, list, index, hasDuplicate)
            step as BulkDuplicateStep.Continue
            list = step.entries
            start = step.startIndex
        }
        list shouldBe listOf("a", "c", "e")
    }
}
