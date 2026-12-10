package eu.kanade.tachiyomi.ui

import eu.kanade.domain.ui.model.ContentVisibility
import eu.kanade.tachiyomi.ui.home.HomeMediaFilter
import eu.kanade.tachiyomi.ui.home.restrictedTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HomeFilterRestrictionTest {

    @Test
    fun `everything visible leaves the filter alone`() {
        HomeMediaFilter.entries.forEach {
            assertEquals(it, it.restrictedTo(ContentVisibility()))
        }
    }

    @Test
    fun `hiding anime narrows the home feed to reading`() {
        val v = ContentVisibility(anime = false)
        assertEquals(HomeMediaFilter.MANGA_ONLY, HomeMediaFilter.ALL.restrictedTo(v))
        assertEquals(HomeMediaFilter.MANGA_ONLY, HomeMediaFilter.VIDEO_ONLY.restrictedTo(v))
    }

    @Test
    fun `hiding manga and novels narrows the home feed to videos`() {
        val v = ContentVisibility(manga = false, novels = false)
        assertEquals(HomeMediaFilter.VIDEO_ONLY, HomeMediaFilter.ALL.restrictedTo(v))
    }

    @Test
    fun `hiding only novels keeps reading in the feed`() {
        assertEquals(HomeMediaFilter.ALL, HomeMediaFilter.ALL.restrictedTo(ContentVisibility(novels = false)))
    }
}
