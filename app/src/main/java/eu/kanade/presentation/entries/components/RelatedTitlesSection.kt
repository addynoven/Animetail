package eu.kanade.presentation.entries.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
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
 * The related titles of an entry in one place, between the description and the item list: the order ("Watch
 * order" for anime, "Reading order" for manga and novels: prequels, sequels, "you are here"), a chip that always
 * says how many side stories and spin-offs exist, and one row of recommendations. Each section is hidden when it
 * has nothing, so a standalone title shows no order.
 *
 * Entries the source relates come first and open in the source. What a provider (AniList) adds is looked up in the
 * user's sources and opens the entry; only when nothing matches does it open a search. A long press opens the search.
 *
 * @param L the app's entry model (anime or manga).
 * @param local the source's own relations as (entry, group label) pairs.
 * @param localRecommendations entries the source relates as recommendations, the source website's suggestions
 * and the last-resort keyword search results.
 * @param orderTitle the title of the order section.
 * @param onSeeAll Opens the full "More like these" page. `null` unless the keyword search produced the row.
 */
@Composable
fun <L> RelatedTitlesSectionContent(
    orderTitle: String,
    local: List<Pair<L, String?>>,
    localRecommendations: List<L>,
    titles: RelatedTitles,
    titleOf: (L) -> String,
    coverOf: (L) -> Any?,
    onRelatedClick: (L) -> Unit,
    onRelatedLongClick: (L) -> Unit,
    onRelatedMediaClick: suspend (RelatedMedia) -> Unit,
    onRelatedMediaLongClick: (RelatedMedia) -> Unit,
    onSeeAll: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val merged = remember(local, titles) { WatchOrder.merge(local, titles, titleOf) }
    val recommendations = remember(localRecommendations, titles) {
        WatchOrder.recommendations(localRecommendations, titles, titleOf = titleOf)
    }

    // A provider's title has no entry yet: a tap looks for it in the sources (the tile shows a spinner meanwhile).
    val scope = rememberCoroutineScope()
    var resolving by remember { mutableStateOf<RelatedMedia?>(null) }
    val openMedia: (RelatedMedia) -> Unit = { media ->
        if (resolving == null) {
            scope.launch {
                resolving = media
                try {
                    onRelatedMediaClick(media)
                } finally {
                    resolving = null
                }
            }
        }
    }

    if (!merged.hasOrder && recommendations.isEmpty()) return

    Column(modifier = modifier.padding(bottom = MaterialTheme.padding.medium)) {
        if (merged.hasOrder) {
            SectionTitle(orderTitle)
            // A chain of only "you are here" is not shown: a work with only adaptations has no chain.
            if (merged.chain.any { it !is WatchOrder.Item.External || it.media.kind != RelatedKind.CURRENT }) {
                ItemsRow(merged.chain, titleOf, coverOf, onRelatedClick, onRelatedLongClick, openMedia, onRelatedMediaLongClick, resolving)
            }
            if (merged.adaptations.isNotEmpty()) {
                // Always visible, never folded into the side stories chip.
                val onlySources = merged.adaptations.all { it.media.kind == RelatedKind.SOURCE }
                Text(
                    text = stringResource(
                        if (onlySources) TLMR.strings.related_based_on else TLMR.strings.related_adaptations,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(
                        start = MaterialTheme.padding.small,
                        top = MaterialTheme.padding.small,
                    ),
                )
                ItemsRow(merged.adaptations, titleOf, coverOf, onRelatedClick, onRelatedLongClick, openMedia, onRelatedMediaLongClick, resolving)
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
                    ItemsRow(
                        merged.sideStories,
                        titleOf,
                        coverOf,
                        onRelatedClick,
                        onRelatedLongClick,
                        openMedia,
                        onRelatedMediaLongClick,
                        resolving,
                    )
                }
            }
        }

        if (recommendations.isNotEmpty()) {
            SectionTitle(stringResource(TLMR.strings.label_recommendations), onSeeAll)
            ItemsRow(recommendations, titleOf, coverOf, onRelatedClick, onRelatedLongClick, openMedia, onRelatedMediaLongClick, resolving)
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
private fun <L> ItemsRow(
    items: List<WatchOrder.Item<L>>,
    titleOf: (L) -> String,
    coverOf: (L) -> Any?,
    onRelatedClick: (L) -> Unit,
    onRelatedLongClick: (L) -> Unit,
    onRelatedMediaClick: (RelatedMedia) -> Unit,
    onRelatedMediaLongClick: (RelatedMedia) -> Unit,
    resolving: RelatedMedia?,
) {
    LazyRow(
        contentPadding = PaddingValues(MaterialTheme.padding.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
    ) {
        items(items) { item ->
            when (item) {
                is WatchOrder.Item.Local -> RelatedCard(
                    cover = coverOf(item.entry),
                    title = titleOf(item.entry),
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
                        onLongClick = if (isCurrent) null else ({ onRelatedMediaLongClick(item.media) }),
                        loading = resolving == item.media,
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
    RelatedKind.SOURCE -> TLMR.strings.related_kind_source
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
    loading: Boolean = false,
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
            Box(contentAlignment = Alignment.Center) {
                AsyncImage(
                    model = cover,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .alpha(if (loading) 0.4f else 1f),
                )
                if (loading) CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            }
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
