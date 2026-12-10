package eu.kanade.domain.ui

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.ui.model.AppMode
import eu.kanade.domain.ui.model.ContentVisibility
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

/**
 * Simple/Advanced mode and which content types are shown.
 *
 * These are normal (backed up) preferences on purpose, and every default is today's behaviour, so an
 * install or a backup without these keys behaves exactly as before.
 */
@Inject
@SingleIn(AppScope::class)
class ModePreferences(
    preferenceStore: PreferenceStore,
) {
    val appMode: Preference<AppMode> = preferenceStore.getEnum("app_mode", AppMode.ADVANCED)

    val showManga: Preference<Boolean> = preferenceStore.getBoolean("show_content_manga", true)
    val showNovels: Preference<Boolean> = preferenceStore.getBoolean("show_content_novels", true)
    val showAnime: Preference<Boolean> = preferenceStore.getBoolean("show_content_anime", true)
    val showLive: Preference<Boolean> = preferenceStore.getBoolean("show_content_live", true)

    /** The choices as stored, whatever the mode. Live TV is hidden in Simple only by [visibility]. */
    fun storedVisibility(): ContentVisibility = ContentVisibility(
        manga = showManga.get(),
        novels = showNovels.get(),
        anime = showAnime.get(),
        live = showLive.get(),
    )

    /** What the app shows right now: the stored choices as seen from the current mode. */
    fun visibility(): ContentVisibility = storedVisibility().forMode(appMode.get())

    fun visibilityFlow(): Flow<ContentVisibility> = combine(
        showManga.changes(),
        showNovels.changes(),
        showAnime.changes(),
        showLive.changes(),
        appMode.changes(),
    ) { manga, novels, anime, live, mode -> ContentVisibility(manga, novels, anime, live).forMode(mode) }
        .distinctUntilChanged()

    /**
     * Switches mode. Only preferences change, never any data. Switching to Simple while the only thing left
     * on is Live TV (which Simple doesn't offer) turns the reading and watching types back on, otherwise the
     * app would have nothing to show.
     */
    fun setMode(mode: AppMode) {
        if (mode == AppMode.SIMPLE && !storedVisibility().forMode(mode).anyVisible) {
            showManga.set(true)
            showNovels.set(true)
            showAnime.set(true)
        }
        appMode.set(mode)
    }

    fun setVisibility(visibility: ContentVisibility) {
        showManga.set(visibility.manga)
        showNovels.set(visibility.novels)
        showAnime.set(visibility.anime)
        showLive.set(visibility.live)
    }
}
