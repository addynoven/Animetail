package mihon.feature.migration.list.search

import eu.kanade.tachiyomi.ui.browse.smartsearch.recommendationLongPressRoute
import eu.kanade.tachiyomi.ui.browse.smartsearch.recommendationTapRoute
import eu.kanade.tachiyomi.ui.browse.smartsearch.smartSearchFallbackRoute
import io.kotest.matchers.shouldBe
import mihon.core.navigation.BrowseAnimeSourceRoute
import mihon.core.navigation.BrowseMangaSourceRoute
import mihon.core.navigation.FindInSourceRoute
import mihon.core.navigation.SmartSearchRoute
import org.junit.jupiter.api.Test

class RecommendationRoutesTest {

    @Test
    fun `a tap searches the source of the open entry`() {
        recommendationTapRoute("Berserk", anime = false, entryAnime = false, entrySourceId = 7L) shouldBe
            SmartSearchRoute(7L, "Berserk", anime = false, fallbackToPicker = true)
        recommendationTapRoute("Frieren", anime = true, entryAnime = true, entrySourceId = 9L) shouldBe
            SmartSearchRoute(9L, "Frieren", anime = true, fallbackToPicker = true)
    }

    @Test
    fun `without a usable source a tap lists the sources`() {
        recommendationTapRoute("Berserk", anime = false, entryAnime = false, entrySourceId = null) shouldBe
            FindInSourceRoute("Berserk", anime = false)
    }

    @Test
    fun `a recommendation of the other media type is not looked up in this source`() {
        // The anime adaptation of a manga: a manga source cannot hold it.
        recommendationTapRoute("Berserk", anime = true, entryAnime = false, entrySourceId = 7L) shouldBe
            FindInSourceRoute("Berserk", anime = true)
    }

    @Test
    fun `a long press always lets the user choose`() {
        recommendationLongPressRoute("Berserk", anime = false) shouldBe FindInSourceRoute("Berserk", anime = false)
    }

    @Test
    fun `no match in the entry source falls back to the source list, a picked source to its browse screen`() {
        smartSearchFallbackRoute(7L, "Berserk", anime = false, fallbackToPicker = true) shouldBe
            FindInSourceRoute("Berserk", anime = false)
        smartSearchFallbackRoute(7L, "Berserk", anime = false, fallbackToPicker = false) shouldBe
            BrowseMangaSourceRoute(7L, "Berserk")
        smartSearchFallbackRoute(9L, "Frieren", anime = true, fallbackToPicker = false) shouldBe
            BrowseAnimeSourceRoute(9L, "Frieren")
    }
}
