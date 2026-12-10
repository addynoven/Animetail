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
        val chosen = ContentVisibility(manga = true, novels = false, anime = true, live = false)
        prefs.setVisibility(chosen)
        assertEquals(chosen, prefs.visibility())
        assertFalse(prefs.showLive.get())
    }

    @Test
    fun `live tv is not offered in simple and comes back in advanced`() {
        val prefs = ModePreferences(InMemoryPreferenceStore())
        prefs.setMode(AppMode.SIMPLE)
        assertFalse(prefs.visibility().live)
        assertEquals(listOf(WatchSubTab.VIDEOS), prefs.visibility().watchSubTabs)
        assertTrue(prefs.showLive.get()) // the stored choice is untouched
        prefs.setMode(AppMode.ADVANCED)
        assertTrue(prefs.visibility().live)
    }

    @Test
    fun `switching to simple with only live on does not leave an empty app`() {
        val prefs = ModePreferences(InMemoryPreferenceStore())
        prefs.setVisibility(ContentVisibility(manga = false, novels = false, anime = false, live = true))
        prefs.setMode(AppMode.SIMPLE)
        assertTrue(prefs.visibility().anyVisible)
        assertTrue(prefs.visibility().manga && prefs.visibility().anime)
    }

    @Test
    fun `switching mode never changes the other choices`() {
        val prefs = ModePreferences(InMemoryPreferenceStore())
        val chosen = ContentVisibility(manga = true, novels = false, anime = true, live = true)
        prefs.setVisibility(chosen)
        prefs.setMode(AppMode.SIMPLE)
        prefs.setMode(AppMode.ADVANCED)
        assertEquals(chosen, prefs.storedVisibility())
    }

    @Test
    fun `offered content types per mode`() {
        assertEquals(
            listOf(ContentKind.MANGA, ContentKind.NOVELS, ContentKind.ANIME),
            ContentVisibility.offeredIn(AppMode.SIMPLE),
        )
        assertEquals(ContentKind.entries, ContentVisibility.offeredIn(AppMode.ADVANCED))
        assertEquals(ContentKind.entries, ContentVisibility.offeredIn(null))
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
    fun `advanced wizard is the existing steps behind the mode and content questions`() {
        assertEquals(
            listOf(
                OnboardingStepKind.MODE,
                OnboardingStepKind.CONTENT_TYPES,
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
