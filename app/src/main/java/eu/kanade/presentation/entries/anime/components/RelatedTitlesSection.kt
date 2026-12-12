package eu.kanade.presentation.entries.anime.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import eu.kanade.presentation.entries.components.RelatedTitlesSectionContent
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeRelationGroup
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * The related titles of an anime in one place, between the description and the episodes: the "Watch order",
 * a chip for the side stories and one row of recommendations (see [RelatedTitlesSectionContent]).
 *
 * @param sourceRecommendations Entries the source website suggested or the last-resort keyword search found.
 * @param onSeeAll Opens the full "More like these" page. `null` unless the keyword search produced the row.
 */
@Composable
fun RelatedTitlesSection(
    relations: List<AnimeRelationGroup>,
    sourceRecommendations: List<Anime>,
    titles: RelatedTitles,
    onRelatedClick: (Anime) -> Unit,
    onRelatedLongClick: (Anime) -> Unit,
    onRelatedMediaClick: suspend (RelatedMedia) -> Unit,
    onRelatedMediaLongClick: (RelatedMedia) -> Unit,
    onSeeAll: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val local = remember(relations) {
        relations.filterNot { it.isRecommendation }
            .flatMap { group -> group.anime.map { it to group.name } }
    }
    val localRecommendations = remember(relations, sourceRecommendations) {
        (relations.filter { it.isRecommendation }.flatMap { it.anime } + sourceRecommendations)
            .distinctBy { it.url }
    }
    RelatedTitlesSectionContent(
        orderTitle = stringResource(TLMR.strings.related_watch_order),
        local = local,
        localRecommendations = localRecommendations,
        titles = titles,
        titleOf = { it.title },
        coverOf = { it.asAnimeCover() },
        onRelatedClick = onRelatedClick,
        onRelatedLongClick = onRelatedLongClick,
        onRelatedMediaClick = onRelatedMediaClick,
        onRelatedMediaLongClick = onRelatedMediaLongClick,
        onSeeAll = onSeeAll,
        modifier = modifier,
    )
}
