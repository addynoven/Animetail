package eu.kanade.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.dynamiccolor.ColorSpec
import mihon.app.di.appGraph

/**
 * Themes [content] from a single cover color, cross-fading when the seed changes.
 *
 * With a null [seedColor] the surrounding theme is left alone. The content is moved, not recreated, when the seed
 * appears or goes away, so scroll positions and other remembered state survive. The seed is meant to be read
 * synchronously from the cover color cache, so a cover that is already known is themed from the first frame.
 *
 * Idea from Komikku's `TachiyomiTheme(seedColor = ...)` (Apache-2.0).
 */
@Composable
fun CoverSeedTheme(
    seedColor: Color?,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val uiPreferences = remember(context) { context.appGraph.uiPreferences }
    val currentContent by rememberUpdatedState(content)
    val stableContent = remember { movableContentOf { currentContent() } }

    if (seedColor == null) {
        stableContent()
        return
    }

    DynamicMaterialExpressiveTheme(
        seedColor = seedColor,
        isDark = isSystemInDarkTheme(),
        isAmoled = uiPreferences.themeDarkAmoled.get(),
        style = uiPreferences.themeCoverBasedStyle.get(),
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
        animate = true,
        content = stableContent,
    )
}
