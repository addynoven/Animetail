/*
 * Layout adapted from Neko (https://github.com/nekomangaorg/Neko), Apache License 2.0:
 * org.nekomanga.presentation.screens.manga (MangaScreen header: blurred cover banner, title, author and
 * artist, status, a stats line with flag, rating, follows and comments, a row of action buttons, the
 * description with More/Less, and tag chips). Rewritten for this app's Manga model and chapter list.
 */
package eu.kanade.presentation.entries.manga.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.ui.simple.neko.dex.DexDetails
import eu.kanade.tachiyomi.ui.simple.neko.dex.MangaDexApi
import mihon.app.di.appGraph
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import java.text.NumberFormat

/** The whole top of the title page in Simple mode (replaces the info box, action row and description). */
@Composable
fun NekoMangaHeader(
    manga: Manga,
    topPadding: Dp,
    onFavoriteClick: () -> Unit,
    onArtworkClick: () -> Unit,
    onSimilarClick: (() -> Unit)?,
    onWebViewClick: (() -> Unit)?,
    onTrackingClick: () -> Unit,
    onTagClick: (String) -> Unit,
) {
    val context = LocalContext.current
    val graph = remember { context.appGraph }
    val details by produceState<DexDetails?>(initialValue = null, manga.url) {
        val uuid = MangaDexApi.uuidOf(manga.url) ?: return@produceState
        value = MangaDexApi(graph.networkHelper, graph.json).details(uuid)
    }

    Column {
        // Banner: the blurred cover with the text over it
        Box(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(manga).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                    }
                    .blur(6.dp)
                    .alpha(0.75f),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topPadding + 120.dp, start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) {
                Text(
                    text = manga.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                )
                val people = listOfNotNull(manga.author, manga.artist).distinct().joinToString(" · ")
                if (people.isNotBlank()) {
                    Text(text = people, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f))
                }
                Text(
                    text = statusText(manga.status),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = 4.dp),
                )
                details?.let { StatsLine(it) }
            }
        }

        // Action buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onFavoriteClick, shape = RoundedCornerShape(50)) {
                Icon(
                    imageVector = if (manga.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = null,
                    tint = if (manga.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            NekoActionButton(Icons.Outlined.Image, stringResource(TLMR.strings.neko_artwork), onArtworkClick)
            if (onSimilarClick != null) {
                NekoActionButton(Icons.Outlined.Hub, stringResource(TLMR.strings.neko_similar), onSimilarClick)
            }
            NekoActionButton(Icons.Outlined.Sync, stringResource(MR.strings.action_track), onTrackingClick)
            if (onWebViewClick != null) {
                NekoActionButton(Icons.Outlined.Language, stringResource(MR.strings.action_open_in_web_view), onWebViewClick)
            }
        }

        Description(manga = manga, onTagClick = onTagClick)
    }
}

@Composable
private fun NekoActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shape = RoundedCornerShape(50)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(text = text, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
    }
}

@Composable
private fun StatsLine(details: DexDetails) {
    val numbers = remember { NumberFormat.getInstance() }
    Row(
        modifier = Modifier.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        flagEmoji(details.originalLanguage)?.let { Text(text = it, style = MaterialTheme.typography.titleLarge) }
        details.rating?.let { Stat(Icons.Filled.Star, "%.2f".format(it)) }
        details.follows?.let { Stat(Icons.Outlined.Bookmark, numbers.format(it)) }
        details.comments?.let { Stat(Icons.Outlined.Comment, numbers.format(it)) }
    }
}

@Composable
private fun Stat(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun Description(manga: Manga, onTagClick: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val description = manga.description
    val tags = manga.genre.orEmpty()
    Column(modifier = Modifier.padding(horizontal = 16.dp).animateContentSize()) {
        if (!description.isNullOrBlank()) {
            if (expanded) {
                MarkdownRender(content = description)
            } else {
                Text(
                    text = description.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (expanded && tags.isNotEmpty()) {
            Text(
                text = stringResource(TLMR.strings.neko_tags),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tags.forEach { tag ->
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .clickable { onTagClick(tag) }
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
        if (!description.isNullOrBlank() || tags.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) TLMR.strings.neko_less else TLMR.strings.neko_more))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun statusText(status: Long): String = stringResource(
    when (status) {
        SManga.ONGOING.toLong() -> MR.strings.ongoing
        SManga.COMPLETED.toLong() -> MR.strings.completed
        SManga.LICENSED.toLong() -> MR.strings.licensed
        SManga.PUBLISHING_FINISHED.toLong() -> MR.strings.publishing_finished
        SManga.CANCELLED.toLong() -> MR.strings.cancelled
        SManga.ON_HIATUS.toLong() -> MR.strings.on_hiatus
        else -> MR.strings.unknown
    },
)

private fun flagEmoji(language: String?): String? {
    val country = when (language) {
        null -> return null
        "en" -> "US"
        "ja" -> "JP"
        "ko" -> "KR"
        "zh", "zh-hk" -> "CN"
        "pt-br" -> "BR"
        "es-la" -> "MX"
        else -> language.take(2).uppercase()
    }
    if (country.length != 2) return null
    return String(Character.toChars(0x1F1E6 + (country[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (country[1] - 'A')))
}
