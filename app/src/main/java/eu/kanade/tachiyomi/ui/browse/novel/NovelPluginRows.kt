package eu.kanade.tachiyomi.ui.browse.novel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.novel.InstalledLnReaderPlugin
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Delete
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
private fun NovelPluginIcon(iconUrl: String?) {
    val defaultIcon = painterResource(R.mipmap.ic_default_source)
    AsyncImage(
        model = iconUrl?.takeIf { it.isNotBlank() },
        contentDescription = null,
        placeholder = defaultIcon,
        error = defaultIcon,
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(8.dp)),
    )
}

@Composable
private fun NovelPluginTexts(
    name: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(text = name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun NovelInstalledPluginRow(
    plugin: InstalledLnReaderPlugin,
    onToggle: (Boolean) -> Unit,
    onUninstall: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NovelPluginIcon(plugin.iconUrl)
        Spacer(modifier = Modifier.width(12.dp))
        NovelPluginTexts(
            name = plugin.name,
            subtitle = "${plugin.lang} • v${plugin.version}",
            modifier = Modifier.weight(1f),
        )
        Switch(checked = plugin.enabled, onCheckedChange = onToggle)
        IconButton(onClick = onUninstall) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Delete,
                contentDescription = stringResource(TLMR.strings.novel_plugins_uninstall),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** A plugin offered by a store, with install / update / uninstall depending on what is installed. */
@Composable
fun NovelStorePluginRow(
    entry: NovelPluginEntry,
    isInstalling: Boolean,
    showStoreName: Boolean,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    val item = entry.item
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NovelPluginIcon(item.iconUrl)
        Spacer(modifier = Modifier.width(12.dp))
        val versionLine = "${item.lang} • v${item.version}"
        NovelPluginTexts(
            name = item.name,
            subtitle = if (showStoreName) {
                "$versionLine • " + stringResource(TLMR.strings.novel_plugins_from_store, entry.store.name)
            } else {
                versionLine
            },
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                isInstalling -> CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)

                entry.installed == null -> Button(onClick = onInstall) { Text(stringResource(MR.strings.ext_install)) }

                else -> {
                    if (entry.hasUpdate) {
                        Button(onClick = onInstall) { Text(stringResource(MR.strings.ext_update)) }
                    } else {
                        TextButton(onClick = onUninstall) { Text(stringResource(MR.strings.ext_uninstall)) }
                    }
                    if (entry.hasUpdate) {
                        IconButton(onClick = onUninstall) {
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Delete,
                                contentDescription = stringResource(TLMR.strings.novel_plugins_uninstall),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}
