package eu.kanade.domain.entries.manga.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.entries.manga.model.toSManga
import eu.kanade.domain.items.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.track.manga.interactor.AddMangaTracks
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.items.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.domain.source.manga.service.MangaSourceManager
import kotlin.time.Clock

/**
 * Puts a manga in the library: categories, default chapter flags, enhanced trackers, the favorite flag, and then
 * the details and chapter list from the source so the entry is not empty until the next library update.
 * Browse and bulk add both go through here.
 */
@Inject
class AddMangaToLibrary(
    private val sourceManager: MangaSourceManager,
    private val setMangaCategories: SetMangaCategories,
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags,
    private val addTracks: AddMangaTracks,
    private val updateManga: UpdateManga,
    private val getManga: GetManga,
    private val syncChaptersWithSource: SyncChaptersWithSource,
) {

    /** @param categoryIds the categories to put it in, or null to leave them as they are. */
    suspend fun await(manga: Manga, categoryIds: List<Long>? = null) {
        if (categoryIds != null) {
            setMangaCategories.await(manga.id, categoryIds.filter { it != 0L })
        }
        setMangaDefaultChapterFlags.await(manga)
        addTracks.bindEnhancedTrackers(manga, sourceManager.getOrStub(manga.source))
        updateManga.await(MangaUpdate(manga.id) { favoriteAt = Clock.System.now().toEpochMilliseconds() })
        fetchFromSource(manga)
    }

    /** A failing source must not undo the add, so errors are logged and the entry stays in the library. */
    private suspend fun fetchFromSource(manga: Manga) {
        val source = sourceManager.getOrStub(manga.source)
        if (source is StubMangaSource) return
        try {
            withIOContext {
                val local = getManga.await(manga.id) ?: manga
                val update = source.getMangaUpdate(
                    local.toSManga(),
                    emptyList(),
                    fetchDetails = true,
                    fetchChapters = true,
                )
                updateManga.awaitUpdateFromSource(local, update.manga, false)
                syncChaptersWithSource.await(update.chapters, local, source, false)
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            logcat(LogPriority.WARN, e) { "Could not fetch chapters for ${manga.title} after adding it" }
        }
    }
}
