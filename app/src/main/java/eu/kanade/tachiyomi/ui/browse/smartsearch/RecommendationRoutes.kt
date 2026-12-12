package eu.kanade.tachiyomi.ui.browse.smartsearch

import androidx.navigation3.runtime.NavKey
import mihon.core.navigation.BrowseAnimeSourceRoute
import mihon.core.navigation.BrowseMangaSourceRoute
import mihon.core.navigation.FindInSourceRoute
import mihon.core.navigation.SmartSearchRoute

/**
 * Where a normal tap on a recommendation that has only a title goes. The source of the open entry is searched at
 * once, but only for the same kind of media (a manga entry's source cannot hold an anime). Without such a source the
 * user picks one.
 *
 * @param anime Whether the recommendation is an anime.
 * @param entryAnime Whether the open entry is an anime.
 * @param entrySourceId The source of the open entry, `null` when there is none to use.
 */
fun recommendationTapRoute(title: String, anime: Boolean, entryAnime: Boolean, entrySourceId: Long?): NavKey {
    return if (entrySourceId != null && anime == entryAnime) {
        SmartSearchRoute(entrySourceId, title, anime, fallbackToPicker = true)
    } else {
        FindInSourceRoute(title, anime)
    }
}

/** A long press always lets the user choose the source. */
fun recommendationLongPressRoute(title: String, anime: Boolean): NavKey = FindInSourceRoute(title, anime)

/** Where a smart search that found nothing (or failed) in [sourceId] goes. */
fun smartSearchFallbackRoute(sourceId: Long, title: String, anime: Boolean, fallbackToPicker: Boolean): NavKey {
    return when {
        // The open entry's source had nothing: let the user choose another one.
        fallbackToPicker -> FindInSourceRoute(title, anime)
        anime -> BrowseAnimeSourceRoute(sourceId, title)
        else -> BrowseMangaSourceRoute(sourceId, title)
    }
}
