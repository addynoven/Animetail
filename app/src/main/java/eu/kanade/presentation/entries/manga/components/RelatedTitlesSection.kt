package eu.kanade.presentation.entries.manga.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import eu.kanade.presentation.entries.components.RelatedTitlesSectionContent
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * The related titles of a manga or a novel in one place, between the description and the chapters: the
 * "Reading order", a chip for the side stories and one row of recommendations (see
 * [RelatedTitlesSectionContent]). Manga extensions have no typed relations, so the order always comes from a
 * provider (AniList).
 *
 * @param sourceRecommendations Entries the source website suggested or the last-resort keyword search found.
 * @param onSeeAll Opens the full "More like these" page. `null` unless the keyword search produced the row.
 */
@Composable
fun RelatedTitlesSection(
    sourceRecommendations: List<Manga>,
    titles: RelatedTitles,
    onRelatedClick: (Manga) -> Unit,
    onRelatedLongClick: (Manga) -> Unit,
    onRelatedMediaClick: suspend (RelatedMedia) -> Unit,
    onRelatedMediaLongClick: (RelatedMedia) -> Unit,
    onSeeAll: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val localRecommendations = remember(sourceRecommendations) { sourceRecommendations.distinctBy { it.url } }
    RelatedTitlesSectionContent(
        orderTitle = stringResource(TLMR.strings.related_reading_order),
        local = emptyList<Pair<Manga, String?>>(),
        localRecommendations = localRecommendations,
        titles = titles,
        titleOf = { it.title },
        coverOf = { it.asMangaCover() },
        onRelatedClick = onRelatedClick,
        onRelatedLongClick = onRelatedLongClick,
        onRelatedMediaClick = onRelatedMediaClick,
        onRelatedMediaLongClick = onRelatedMediaLongClick,
        onSeeAll = onSeeAll,
        modifier = modifier,
    )
}
