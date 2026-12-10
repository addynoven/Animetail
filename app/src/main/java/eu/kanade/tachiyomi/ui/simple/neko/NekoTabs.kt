package eu.kanade.tachiyomi.ui.simple.neko

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryTab
import eu.kanade.tachiyomi.ui.updates.RecentsTab

// Phase 1 stand-ins; replaced by the ported screens in the next phases.

@Composable
fun NekoLibraryTab() = MangaLibraryTab()

@Composable
fun NekoFeedTab() = RecentsTab()

@Composable
fun NekoBrowseTab() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Browse") }
}
