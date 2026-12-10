package eu.kanade.domain.ui

import eu.kanade.domain.ui.model.AppMode
import eu.kanade.domain.ui.model.ContentKind
import eu.kanade.domain.ui.model.ContentVisibility
import eu.kanade.domain.ui.model.OnboardingStepKind
import eu.kanade.domain.ui.model.ReadSubTab
import eu.kanade.domain.ui.model.WatchSubTab
import eu.kanade.domain.ui.model.onboardingPlan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

class ContentVisibilityTest {

    @Test
    fun `missing keys behave like the app did before modes existed`() {
        val prefs = ModePreferences(InMemoryPreferenceStore())
        assertEquals(AppMode.ADVANCED, prefs.appMode.get())
        assertEquals(ContentVisibility(), prefs.visibility())
        assertTrue(prefs.visibility().live)
        assertEquals(listOf(WatchSubTab.VIDEOS, WatchSubTab.LIVE), prefs.visibility().watchSubTabs)
        assertEquals(
            listOf(ReadSubTab.ALL, ReadSubTab.MANGA, ReadSubTab.NOVELS),
            prefs.visibility().readSubTabs,
        )
    }

    @Test
    fun `visibility round trips through preferences`() {
        val prefs = ModePreferences(InMemoryPreferenceStore())
        prefs.setVisibility(ContentVisibility.SimpleDefault)
        assertEquals(ContentVisibility.SimpleDefault, prefs.visibility())
        assertFalse(prefs.showLive.get())
    }

    @Test
    fun `simple default leaves live tv off`() {
        val v = ContentVisibility.SimpleDefault
        assertTrue(v.manga && v.novels && v.anime)
        assertFalse(v.live)
        assertEquals(listOf(WatchSubTab.VIDEOS), v.watchSubTabs)
    }

    @Test
    fun `library tabs follow the ticked types`() {
        val onlyLive = ContentVisibility(manga = false, novels = false, anime = false, live = true)
        assertTrue(onlyLive.showWatchLibraryTab)
        assertFalse(onlyLive.showReadLibraryTab)
        assertEquals(listOf(WatchSubTab.LIVE), onlyLive.watchSubTabs)

        val novelsOnly = ContentVisibility(manga = false, novels = true, anime = false, live = false)
        assertFalse(novelsOnly.showWatchLibraryTab)
        assertEquals(listOf(ReadSubTab.NOVELS), novelsOnly.readSubTabs)

        val mangaOnly = ContentVisibility(manga = true, novels = false, anime = true, live = false)
        assertEquals(listOf(ReadSubTab.MANGA), mangaOnly.readSubTabs)
    }

    @Test
    fun `browse chips follow the ticked types`() {
        val v = ContentVisibility(manga = true, novels = false, anime = false, live = true)
        assertFalse(v.browseWatch)
        assertTrue(v.browseRead)
        assertFalse(v.browseNovels)
    }

    @Test
    fun `the last visible type cannot be hidden`() {
        val single = ContentVisibility(manga = true, novels = false, anime = false, live = false)
        assertFalse(single.canHide(ContentKind.MANGA))
        assertEquals(single, single.toggled(ContentKind.MANGA, false))
        assertTrue(single.canHide(ContentKind.ANIME)) // already hidden, nothing to lose
        assertEquals(single.copy(anime = true), single.toggled(ContentKind.ANIME, true))
        assertTrue(ContentVisibility().canHide(ContentKind.LIVE))
    }

    @Test
    fun `toggling one type leaves the others alone`() {
        val v = ContentVisibility().toggled(ContentKind.LIVE, false)
        assertEquals(ContentVisibility(live = false), v)
    }

    @Test
    fun `wizard shows only the mode question until it is answered`() {
        assertEquals(listOf(OnboardingStepKind.MODE), onboardingPlan(null))
    }

    @Test
    fun `advanced wizard is the existing steps behind the mode question`() {
        assertEquals(
            listOf(
                OnboardingStepKind.MODE,
                OnboardingStepKind.THEME,
                OnboardingStepKind.STORAGE,
                OnboardingStepKind.PERMISSION,
                OnboardingStepKind.GUIDES,
            ),
            onboardingPlan(AppMode.ADVANCED),
        )
    }

    @Test
    fun `simple wizard asks for content types and skips storage and guides`() {
        val plan = onboardingPlan(AppMode.SIMPLE)
        assertEquals(OnboardingStepKind.MODE, plan.first())
        assertEquals(OnboardingStepKind.CONTENT_TYPES, plan[1])
        assertFalse(OnboardingStepKind.STORAGE in plan)
        assertFalse(OnboardingStepKind.GUIDES in plan)
    }
}
