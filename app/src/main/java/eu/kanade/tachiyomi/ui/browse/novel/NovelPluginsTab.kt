package eu.kanade.tachiyomi.ui.browse.novel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.novel.LnReaderPluginIndexItem
import eu.kanade.tachiyomi.source.novel.LnReaderPluginStore
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.tail.TLMR

@Composable
fun novelPluginsTab(): TabContent {
    val context = LocalContext.current
    val store = remember { context.appGraph.lnReaderPluginStore }
    val scope = rememberCoroutineScope()

    val installedPlugins by store.pluginsFlow.collectAsState()
    var repoUrl by remember { mutableStateOf(store.getRepoUrl()) }
    var showRepoDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<List<LnReaderPluginIndexItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var installingIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun reloadCatalog(url: String = repoUrl) {
        scope.launch {
            isLoading = true
            errorMsg = null
            store.fetchCatalog(url)
                .onSuccess {
                    catalog = it
                    isLoading = false
                }
                .onFailure {
                    errorMsg = it.message ?: "Failed to load catalog"
                    isLoading = false
                }
        }
    }

    LaunchedEffect(repoUrl) {
        reloadCatalog(repoUrl)
    }

    return TabContent(
        titleRes = TLMR.strings.label_novel_plugins,
        actions = listOf(
            AppBar.Action(
                title = "Edit repo URL",
                icon = MaterialSymbols.Rounded.Edit,
                onClick = { showRepoDialog = true },
            ),
            AppBar.Action(
                title = "Refresh",
                icon = MaterialSymbols.Rounded.Refresh,
                onClick = { reloadCatalog() },
            ),
        ),
        content = { contentPadding, snackbarHostState ->
            val installedMap = remember(installedPlugins) { installedPlugins.associateBy { it.id } }
            val q = searchQuery.trim()
            val filteredInstalled = remember(installedPlugins, q) {
                if (q.isEmpty()) installedPlugins else installedPlugins.filter {
                    it.name.contains(q, true) || it.lang.contains(q, true) || it.site.contains(q, true)
                }
            }
            val filteredCatalog = remember(catalog, q) {
                if (q.isEmpty()) catalog else catalog.filter {
                    it.name.contains(q, true) || it.lang.contains(q, true) || it.site.contains(q, true)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search LNReader novel plugins") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (filteredInstalled.isNotEmpty()) {
                        item(key = "inst_hdr") {
                            Text(
                                text = "Installed (${filteredInstalled.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(filteredInstalled, key = { "inst_${it.id}" }) { plugin ->
                            val defaultIcon = painterResource(R.mipmap.ic_default_source)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = plugin.iconUrl?.takeIf { it.isNotBlank() },
                                    contentDescription = null,
                                    placeholder = defaultIcon,
                                    error = defaultIcon,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(plugin.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${plugin.lang} • v${plugin.version}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = plugin.enabled,
                                    onCheckedChange = { store.setEnabled(plugin.id, it) },
                                )
                                IconButton(onClick = { store.removePlugin(plugin.id) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Remove",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                        item(key = "inst_div") { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }
                    }

                    item(key = "cat_hdr") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Available (${filteredCatalog.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                        }
                    }

                    if (errorMsg != null && filteredCatalog.isEmpty()) {
                        item(key = "cat_err") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(errorMsg ?: "Error", color = MaterialTheme.colorScheme.error)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(onClick = { reloadCatalog() }) { Text("Retry") }
                                }
                            }
                        }
                    } else {
                        items(filteredCatalog, key = { "cat_${it.id}" }) { item ->
                            val existing = installedMap[item.id]
                            val isInstalling = item.id in installingIds
                            val defaultIcon = painterResource(R.mipmap.ic_default_source)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = item.iconUrl?.takeIf { it.isNotBlank() },
                                    contentDescription = null,
                                    placeholder = defaultIcon,
                                    error = defaultIcon,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${item.lang} • v${item.version}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                when {
                                    isInstalling -> CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    existing?.version == item.version -> FilledTonalButton(onClick = {}) { Text("Installed") }
                                    else -> Button(
                                        onClick = {
                                            scope.launch {
                                                installingIds = installingIds + item.id
                                                store.installPlugin(item)
                                                    .onSuccess { snackbarHostState.showSnackbar("Installed ${item.name}") }
                                                    .onFailure { snackbarHostState.showSnackbar("Install failed: ${it.message}") }
                                                installingIds = installingIds - item.id
                                            }
                                        },
                                    ) {
                                        Text(if (existing != null) "Update" else "Install")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showRepoDialog) {
                var draftUrl by remember(repoUrl) { mutableStateOf(repoUrl) }
                AlertDialog(
                    onDismissRequest = { showRepoDialog = false },
                    title = { Text("Novel Plugin Repository URL") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draftUrl,
                                onValueChange = { draftUrl = it },
                                label = { Text("LNReader v3 plugins.min.json URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(
                                onClick = { draftUrl = LnReaderPluginStore.DEFAULT_REPO_URL },
                            ) {
                                Text("Reset to default LNReader v3.0.0 repo")
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val trimmed = draftUrl.trim()
                                if (trimmed.isNotEmpty()) {
                                    store.setRepoUrl(trimmed)
                                    repoUrl = trimmed
                                }
                                showRepoDialog = false
                            },
                        ) {
                            Text("Save")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showRepoDialog = false }) {
                            Text("Cancel")
                        }
                    },
                )
            }
        },
    )
}
