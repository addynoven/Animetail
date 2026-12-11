package eu.kanade.tachiyomi.ui.browse.bulk

import dev.zacsweers.metro.Inject
import eu.kanade.domain.entries.anime.interactor.AddAnimeToLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.firstOrNull
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.entries.anime.interactor.GetDuplicateLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.library.service.LibraryPreferences

/** Builds the bulk favorite controller for screens that list anime. */
@Inject
class AnimeBulkFavorite(
    private val getDuplicateLibraryAnime: GetDuplicateLibraryAnime,
    private val addAnimeToLibrary: AddAnimeToLibrary,
    private val getCategories: GetAnimeCategories,
    private val libraryPreferences: LibraryPreferences,
) {

    fun create(scope: CoroutineScope): BulkFavoriteController<Anime> = BulkFavoriteController(
        scope = scope,
        idOf = { it.id },
        isFavorite = { it.favorite },
        findDuplicates = { getDuplicateLibraryAnime.await(it) },
        addToLibrary = { anime -> addAnimeToLibrary.await(anime, defaultCategoryIds()) },
    )

    /** The default category when one is set, else no category. */
    private suspend fun defaultCategoryIds(): List<Long> {
        val defaultId = libraryPreferences.defaultAnimeCategory.get().toLong()
        val categories = getCategories.subscribe().firstOrNull().orEmpty()
        return categories.firstOrNull { !it.isSystemCategory && it.id == defaultId }?.let { listOf(it.id) }
            .orEmpty()
    }
}
