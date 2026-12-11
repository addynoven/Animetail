package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.theme.CoverSeedTheme
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.ui.reader.ReaderActivity

/**
 * [content] in the app's theme under the reader's own night mode, from [readerThemedContext].
 *
 * Pages sit on the reader background, so a light app over a black reader would otherwise draw dark text on black.
 * [TachiyomiTheme] reads that from the configuration, which the view-based viewers got by inflating their views
 * from a reader-themed context.
 *
 * The page chrome (loading ring, chapter transition, error page) also takes the cover color of the open entry, like
 * the rest of the reader.
 */
@Composable
fun ReaderThemedContent(readerThemedContext: Context, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalContext provides readerThemedContext,
        LocalConfiguration provides readerThemedContext.resources.configuration,
    ) {
        TachiyomiTheme {
            CoverSeedTheme(seedColor = readerThemedContext.readerCoverSeed(), content = content)
        }
    }
}

/** The cover seed of the [ReaderActivity] this view context belongs to. Reads snapshot state, so call it in composition. */
fun Context.readerCoverSeed(): Color? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is ReaderActivity) return current.coverSeedColor
        current = current.baseContext
    }
    return null
}
