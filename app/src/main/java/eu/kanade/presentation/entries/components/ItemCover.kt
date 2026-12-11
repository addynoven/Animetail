package eu.kanade.presentation.entries.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import eu.kanade.presentation.util.rememberResourceBitmapPainter
import eu.kanade.tachiyomi.R
import mihon.app.di.appGraph
import tachiyomi.domain.cover.model.coverOwnerOf

enum class ItemCover(val ratio: Float) {
    Square(1f / 1f),
    Book(2f / 3f),
    Thumb(16f / 9f),
    ;

    /**
     * [bgColor] and [tint] paint the loading and error states. When they are null and the library is colored,
     * they come from the cover colors cached for [data], so a cover that was seen before loads as a patch of its
     * own color with a matching spinner instead of a gray box.
     */
    @Composable
    operator fun invoke(
        data: Any?,
        modifier: Modifier = Modifier,
        contentDescription: String = "",
        shape: Shape = MaterialTheme.shapes.extraSmall,
        onClick: (() -> Unit)? = null,
        bgColor: Color? = null,
        tint: Color? = null,
    ) {
        val colors = rememberCoverPlaceholderColors(data, bgColor, tint)
        val placeholderModifier = Modifier
            .fillMaxSize()
            .background(colors.background)
        val errorPainter = rememberResourceBitmapPainter(id = R.drawable.cover_error)

        SubcomposeAsyncImage(
            model = data,
            loading = {
                Box(modifier = placeholderModifier) {
                    CircularProgressIndicator(
                        color = colors.tint,
                        strokeWidth = 2.dp,
                        modifier = Modifier
                            .size(PlaceholderSpinnerSize)
                            .align(Alignment.Center),
                    )
                }
            },
            error = {
                Box(modifier = placeholderModifier) {
                    Image(
                        painter = errorPainter,
                        contentDescription = contentDescription,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            },
            contentDescription = contentDescription,
            modifier = modifier
                .aspectRatio(ratio)
                .clip(shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            role = Role.Button,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                ),
            contentScale = ContentScale.Crop,
        )
    }
}

private data class CoverPlaceholderColors(val background: Color, val tint: Color)

@Composable
private fun rememberCoverPlaceholderColors(data: Any?, bgColor: Color?, tint: Color?): CoverPlaceholderColors {
    val context = LocalContext.current
    val graph = remember(context) { context.appGraph }
    val colored by remember(graph) { graph.uiPreferences.libraryColored.changes() }
        .collectAsState(initial = graph.uiPreferences.libraryColored.get())

    val owner = remember(data) { coverOwnerOf(data) }
    // Read in composition: the state map behind the store recomposes this when the colors arrive.
    val cached = if (colored && owner != null) graph.coverMetadataStore.get(owner.type, owner.entryId) else null

    return CoverPlaceholderColors(
        background = bgColor ?: cached?.dominantColor?.let { Color(it) } ?: CoverPlaceholderColor,
        tint = tint ?: cached?.titleTextColor?.let { Color(it).copy(alpha = 1f) } ?: CoverPlaceholderOnBgColor,
    )
}

private val PlaceholderSpinnerSize = 24.dp
private val CoverPlaceholderColor = Color(0x1F888888)
private val CoverPlaceholderOnBgColor = Color(0x8F888888)

