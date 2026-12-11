package eu.kanade.tachiyomi.ui.browse.bulk

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.entries.BulkDuplicateChoice
import java.util.Collections

class BulkFavoriteControllerTest {

    private data class Entry(val id: Long, val title: String, val favorite: Boolean = false)

    private val library = setOf("b", "d")
    private val added = Collections.synchronizedList(mutableListOf<Long>())
    private val failOn = mutableSetOf<Long>()

    private fun controller() = BulkFavoriteController(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        idOf = { it: Entry -> it.id },
        isFavorite = { it.favorite },
        findDuplicates = { e -> if (e.title in library) listOf(Entry(100 + e.id, e.title, true)) else emptyList() },
        addToLibrary = { e ->
            if (e.id in failOn) error("source down")
            added += e.id
        },
    )

    private fun entries() = listOf(Entry(1, "a"), Entry(2, "b"), Entry(3, "c"), Entry(4, "d"), Entry(5, "e"))

    private suspend fun BulkFavoriteController<Entry>.waitUntil(check: (BulkFavoriteState<Entry>) -> Boolean) =
        withTimeout(5_000) { state.first(check) }

    private fun BulkFavoriteController<Entry>.selectAllAndAdd() {
        selectAll(entries())
        addSelectionToLibrary()
    }

    @Test
    fun `adds everything when nothing is a duplicate`() = runBlocking {
        val c = controller()
        c.selectAll(listOf(Entry(1, "a"), Entry(3, "c")))
        c.addSelectionToLibrary()
        c.waitUntil { !it.isRunning && it.selection.isEmpty() }
        assertEquals(listOf(1L, 3L), added)
    }

    @Test
    fun `stops on the first duplicate and adds nothing yet`() = runBlocking {
        val c = controller()
        c.selectAllAndAdd()
        val state = c.waitUntil { it.dialog != null }
        val dialog = state.dialog as BulkFavoriteState.Dialog.Duplicate<Entry>
        assertEquals(2L, dialog.entries[dialog.index].id)
        assertEquals("b", dialog.duplicate.title)
        assertEquals(emptyList<Long>(), added)
    }

    @Test
    fun `allow it then skip it walks the whole selection`() = runBlocking {
        val c = controller()
        c.selectAllAndAdd()
        c.waitUntil { it.dialog != null }
        c.onDuplicateChoice(BulkDuplicateChoice.AllowIt)
        val second = c.waitUntil { (it.dialog as? BulkFavoriteState.Dialog.Duplicate<Entry>)?.index == 3 }
        assertNotNull(second.dialog)
        c.onDuplicateChoice(BulkDuplicateChoice.SkipIt)
        c.waitUntil { !it.isRunning && it.dialog == null && it.selection.isEmpty() }
        assertEquals(listOf(1L, 2L, 3L, 5L), added)
    }

    @Test
    fun `skip all adds only the entries that are not duplicates`() = runBlocking {
        val c = controller()
        c.selectAllAndAdd()
        c.waitUntil { it.dialog != null }
        c.onDuplicateChoice(BulkDuplicateChoice.SkipAll)
        c.waitUntil { !it.isRunning && it.selection.isEmpty() }
        assertEquals(listOf(1L, 3L, 5L), added)
    }

    @Test
    fun `allow all adds duplicates too`() = runBlocking {
        val c = controller()
        c.selectAllAndAdd()
        c.waitUntil { it.dialog != null }
        c.onDuplicateChoice(BulkDuplicateChoice.AllowAll)
        c.waitUntil { !it.isRunning && it.selection.isEmpty() }
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), added)
    }

    @Test
    fun `cancel adds nothing and keeps the selection`() = runBlocking {
        val c = controller()
        c.selectAllAndAdd()
        c.waitUntil { it.dialog != null }
        c.onDuplicateChoice(BulkDuplicateChoice.Cancel)
        val state = c.waitUntil { !it.isRunning }
        assertNull(state.dialog)
        assertEquals(5, state.selection.size)
        assertEquals(emptyList<Long>(), added)
    }

    @Test
    fun `one entry failing does not stop the others`() = runBlocking {
        failOn += 1L
        val c = controller()
        c.selectAll(listOf(Entry(1, "a"), Entry(3, "c")))
        c.addSelectionToLibrary()
        c.waitUntil { !it.isRunning && it.selection.isEmpty() }
        assertEquals(listOf(3L), added)
    }

    @Test
    fun `entries already in the library are not added again`() = runBlocking {
        val c = controller()
        c.selectAll(listOf(Entry(1, "a", favorite = true), Entry(3, "c")))
        c.addSelectionToLibrary()
        c.waitUntil { !it.isRunning && it.selection.isEmpty() }
        assertEquals(listOf(3L), added)
    }

    @Test
    fun `toggling selects and unselects`() {
        val c = controller()
        c.toggleSelection(Entry(1, "a"))
        assertEquals(true, c.state.value.selectionMode)
        c.toggleSelection(Entry(1, "a"))
        assertEquals(0, c.state.value.selection.size)
    }
}
