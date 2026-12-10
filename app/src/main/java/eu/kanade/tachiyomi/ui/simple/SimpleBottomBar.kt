/*
 * Adapted from Neko (https://github.com/nekomangaorg/Neko),
 * org.nekomanga.presentation.screens.main.BottomBar, Apache License 2.0.
 * Modified for this app: items are plain slots driven by the Simple shell's tab list.
 */
package eu.kanade.tachiyomi.ui.simple

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

data class SimpleBarItem(
    val title: String,
    val selected: Boolean,
    val icon: @Composable () -> Unit,
    val onClick: () -> Unit,
)

@Composable
fun SimpleBottomBar(items: List<SimpleBarItem>) {
    NavigationBar(modifier = Modifier.fillMaxWidth()) {
        items.forEach { item ->
            NavigationBarItem(
                selected = item.selected,
                onClick = item.onClick,
                icon = item.icon,
                label = { Text(text = item.title) },
            )
        }
    }
}
