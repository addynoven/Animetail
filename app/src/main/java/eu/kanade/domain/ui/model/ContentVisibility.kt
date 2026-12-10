package eu.kanade.domain.ui.model

enum class ContentKind { MANGA, NOVELS, ANIME, LIVE }

/** Sub-tabs of the Watch library tab. */
enum class WatchSubTab { VIDEOS, LIVE }

/** Sub-tabs of the Read library tab. [ALL] is only offered while both manga and novels are shown. */
enum class ReadSubTab { ALL, MANGA, NOVELS }

/**
 * Which content types the user wants to see. Pure visibility: nothing here deletes or stops
 * anything. Defaults show everything, which is how the app behaved before this existed.
 */
data class ContentVisibility(
    val manga: Boolean = true,
    val novels: Boolean = true,
    val anime: Boolean = true,
    val live: Boolean = true,
) {
    operator fun get(kind: ContentKind): Boolean = when (kind) {
        ContentKind.MANGA -> manga
        ContentKind.NOVELS -> novels
        ContentKind.ANIME -> anime
        ContentKind.LIVE -> live
    }

    val anyVisible: Boolean get() = manga || novels || anime || live

    /** Live TV is a sub-tab of the Watch library tab, so that tab stays while either is on. */
    val showWatchLibraryTab: Boolean get() = anime || live
    val showReadLibraryTab: Boolean get() = manga || novels

    val watchSubTabs: List<WatchSubTab>
        get() = buildList {
            if (anime) add(WatchSubTab.VIDEOS)
            if (live) add(WatchSubTab.LIVE)
        }

    val readSubTabs: List<ReadSubTab>
        get() = when {
            manga && novels -> listOf(ReadSubTab.ALL, ReadSubTab.MANGA, ReadSubTab.NOVELS)
            manga -> listOf(ReadSubTab.MANGA)
            novels -> listOf(ReadSubTab.NOVELS)
            else -> emptyList()
        }

    /** Anime, movies and series come from the same sources and screens. */
    val browseWatch: Boolean get() = anime
    val browseRead: Boolean get() = manga
    val browseNovels: Boolean get() = novels

    fun with(kind: ContentKind, visible: Boolean): ContentVisibility = when (kind) {
        ContentKind.MANGA -> copy(manga = visible)
        ContentKind.NOVELS -> copy(novels = visible)
        ContentKind.ANIME -> copy(anime = visible)
        ContentKind.LIVE -> copy(live = visible)
    }

    /** The last visible content type cannot be hidden, otherwise the app would have nothing to show. */
    fun canHide(kind: ContentKind): Boolean = !this[kind] || with(kind, false).anyVisible

    /** Hides or shows [kind]. Hiding the last visible one is ignored. */
    fun toggled(kind: ContentKind, visible: Boolean): ContentVisibility {
        if (!visible && !canHide(kind)) return this
        return with(kind, visible)
    }

    /**
     * What is actually shown in [mode]. Live TV is not offered in Simple, so it is masked there; the stored
     * choice is kept and comes back in Advanced.
     */
    fun forMode(mode: AppMode): ContentVisibility = if (mode == AppMode.SIMPLE) copy(live = false) else this

    companion object {
        /** Content types that can be picked in [mode]. Live TV is Advanced only. */
        fun offeredIn(mode: AppMode?): List<ContentKind> = if (mode == AppMode.SIMPLE) {
            listOf(ContentKind.MANGA, ContentKind.NOVELS, ContentKind.ANIME)
        } else {
            ContentKind.entries
        }
    }
}
