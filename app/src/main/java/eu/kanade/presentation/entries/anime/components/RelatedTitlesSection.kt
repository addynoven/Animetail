package eu.kanade.presentation.entries.anime.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeRelationGroup
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.related.WatchOrder
import tachiyomi.domain.related.model.RelatedKind
import tachiyomi.domain.related.model.RelatedMedia
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

private val CARD_WIDTH = 96.dp

/**
 * The related titles of an anime in one place, between the description and the episodes: the "Watch order"
 * (prequels, sequels, "you are here"), a chip that always says how many side stories and spin-offs exist, and
 * one row of recommendations. Each section is hidden when it has nothing, so a standalone title shows no Watch
 * order.
 *
 * Entries the source relates come first and open in the source. What AniList adds opens a search
 * for the title, like the recommendations screen does.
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
    onRelatedMediaClick: (RelatedMedia) -> Unit,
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
    val merged = remember(local, titles) { WatchOrder.merge(local, titles) { it.title } }
    val recommendations = remember(localRecommendations, titles) {
        WatchOrder.recommendations(localRecommendations, titles, titleOf = { it.title })
    }

    if (!merged.hasOrder && recommendations.isEmpty()) return

    Column(modifier = modifier.padding(bottom = MaterialTheme.padding.medium)) {
        if (merged.hasOrder) {
            SectionTitle(stringResource(TLMR.strings.related_watch_order))
            if (merged.chain.isNotEmpty()) {
                ItemsRow(merged.chain, onRelatedClick, onRelatedLongClick, onRelatedMediaClick)
            }
            if (merged.sideStories.isNotEmpty()) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                // Collapsed, but never hidden: the chip is always there with the count.
                AssistChip(
                    onClick = { expanded = !expanded },
                    label = {
                        Text(
                            if (expanded) {
                                stringResource(TLMR.strings.related_side_stories_hide)
                            } else {
                                pluralStringResource(
                                    TLMR.plurals.related_side_stories_chip,
                                    merged.sideStories.size,
                                    merged.sideStories.size,
                                )
                            },
                        )
                    },
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.small),
                )
                if (expanded) {
                    ItemsRow(merged.sideStories, onRelatedClick, onRelatedLongClick, onRelatedMediaClick)
                }
            }
        }

        if (recommendations.isNotEmpty()) {
            SectionTitle(stringResource(TLMR.strings.label_recommendations), onSeeAll)
            ItemsRow(recommendations, onRelatedClick, onRelatedLongClick, onRelatedMediaClick)
        }
    }
}

@Composable
private fun SectionTitle(text: String, onSeeAll: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = MaterialTheme.padding.small,
                end = MaterialTheme.padding.small,
                top = MaterialTheme.padding.small,
            ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        if (onSeeAll != null) {
            TextButton(onClick = onSeeAll) {
                Text(stringResource(TLMR.strings.related_mangas_more))
            }
        }
    }
}

@Composable
private fun ItemsRow(
    items: List<WatchOrder.Item<Anime>>,
    onRelatedClick: (Anime) -> Unit,
    onRelatedLongClick: (Anime) -> Unit,
    onRelatedMediaClick: (RelatedMedia) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(MaterialTheme.padding.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        items(items) { item ->
            when (item) {
                is WatchOrder.Item.Local -> RelatedCard(
                    cover = item.entry.asAnimeCover(),
                    title = item.entry.title,
                    caption = item.label,
                    highlighted = false,
                    onClick = { onRelatedClick(item.entry) },
                    onLongClick = { onRelatedLongClick(item.entry) },
                )
                is WatchOrder.Item.External -> {
                    val isCurrent = item.media.kind == RelatedKind.CURRENT
                    RelatedCard(
                        cover = item.media.coverUrl,
                        title = item.media.title,
                        caption = item.caption(),
                        highlighted = isCurrent,
                        // The open entry is the one thing in the list there is nothing to open for.
                        onClick = if (isCurrent) null else ({ onRelatedMediaClick(item.media) }),
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchOrder.Item.External.caption(): String {
    val label = stringResource(media.kind.labelRes())
    return if (position != null) "$position · $label" else label
}

@Composable
private fun RelatedKind.labelRes() = when (this) {
    RelatedKind.CURRENT -> TLMR.strings.related_you_are_here
    RelatedKind.PREQUEL -> TLMR.strings.related_kind_prequel
    RelatedKind.SEQUEL -> TLMR.strings.related_kind_sequel
    RelatedKind.PARENT -> TLMR.strings.related_kind_parent
    RelatedKind.SIDE_STORY -> TLMR.strings.related_kind_side_story
    RelatedKind.SPIN_OFF -> TLMR.strings.related_kind_spin_off
    RelatedKind.ALTERNATIVE -> TLMR.strings.related_kind_alternative
    RelatedKind.ADAPTATION -> TLMR.strings.related_kind_adaptation
    RelatedKind.SUMMARY -> TLMR.strings.related_kind_summary
    RelatedKind.OTHER,
    RelatedKind.RECOMMENDATION,
    -> TLMR.strings.related_kind_other
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RelatedCard(
    cover: Any?,
    title: String,
    caption: String?,
    highlighted: Boolean,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .width(CARD_WIDTH)
            .then(
                if (onClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier,
            ),
    ) {
        Card(
            shape = MaterialTheme.shapes.small,
            border = if (highlighted) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
        ) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f),
            )
        }
        if (caption != null) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (highlighted) FontWeight.Bold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
