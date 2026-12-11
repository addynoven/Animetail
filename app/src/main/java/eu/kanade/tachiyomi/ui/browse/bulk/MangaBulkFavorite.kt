package eu.kanade.tachiyomi.ui.browse.bulk

import dev.zacsweers.metro.Inject
import eu.kanade.domain.entries.manga.interactor.AddMangaToLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.firstOrNull
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.entries.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.library.service.LibraryPreferences

/** Builds the bulk favorite controller for screens that list manga. */
@Inject
class MangaBulkFavorite(
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga,
    private val addMangaToLibrary: AddMangaToLibrary,
    private val getCategories: GetMangaCategories,
    private val libraryPreferences: LibraryPreferences,
) {

    fun create(scope: CoroutineScope): BulkFavoriteController<Manga> = BulkFavoriteController(
        scope = scope,
        idOf = { it.id },
        isFavorite = { it.favorite },
        findDuplicates = { getDuplicateLibraryManga.await(it) },
        addToLibrary = { manga -> addMangaToLibrary.await(manga, defaultCategoryIds()) },
    )

    /** The default category when one is set, else no category. */
    private suspend fun defaultCategoryIds(): List<Long> {
        val defaultId = libraryPreferences.defaultCategory.get().toLong()
        val categories = getCategories.subscribe().firstOrNull().orEmpty()
        return categories.firstOrNull { !it.isSystemCategory && it.id == defaultId }?.let { listOf(it.id) }
            .orEmpty()
    }
}
