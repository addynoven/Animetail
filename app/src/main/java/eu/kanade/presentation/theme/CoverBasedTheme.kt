package eu.kanade.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import eu.kanade.tachiyomi.data.coil.CoverSeedLoader
import mihon.app.di.appGraph
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.model.Manga

@Composable
fun CoverBasedTheme(
    anime: Anime,
    content: @Composable () -> Unit,
) {
    CoverBasedThemeImpl(
        type = CoverEntryType.ANIME,
        entryId = anime.id,
        coverData = anime,
        hasCover = anime.thumbnailUrl != null,
        content = content,
    )
}

@Composable
fun CoverBasedTheme(
    manga: Manga,
    content: @Composable () -> Unit,
) {
    CoverBasedThemeImpl(
        type = CoverEntryType.MANGA,
        entryId = manga.id,
        coverData = manga,
        hasCover = manga.thumbnailUrl != null,
        content = content,
    )
}

/**
 * The seed is read synchronously from the cover color cache, so an entry whose cover was seen before is themed
 * from the first frame. A cover that is not cached yet is analysed once and the theme then fades in.
 */
@Composable
private fun CoverBasedThemeImpl(
    type: CoverEntryType,
    entryId: Long,
    coverData: Any,
    hasCover: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val graph = remember(context) { context.appGraph }
    val enabled = graph.uiPreferences.themeCoverBased.get()

    val seed = if (enabled) graph.coverMetadataStore.getVibrantColor(type, entryId) else null

    if (enabled && hasCover && seed == null) {
        LaunchedEffect(type, entryId) {
            CoverSeedLoader.ensureColors(context, graph.coverMetadataStore, type, entryId, coverData)
        }
    }

    CoverSeedTheme(seedColor = seed?.let { Color(it) }, content = content)
}
