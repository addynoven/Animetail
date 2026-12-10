package eu.kanade.presentation.more.settings.screen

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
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
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.novel.InstalledLnReaderPlugin
import eu.kanade.tachiyomi.source.novel.LnReaderPluginIndexItem
import eu.kanade.tachiyomi.source.novel.LnReaderPluginStore
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import mihon.app.di.appGraph
import mihon.core.navigation.LocalBackButtonVisibility
import mihon.core.navigation.LocalNavigator
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
data object SettingsNovelsScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = TLMR.strings.pref_category_novels

    @Composable
    override fun getPreferences(): List<Preference> {
        return listOf(
            Preference.PreferenceItem.TextPreference(
                title = stringResource(TLMR.strings.pref_category_novels),
                subtitle = stringResource(TLMR.strings.pref_novels_summary),
                onClick = {},
            ),
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.current
        val backVisibility = LocalBackButtonVisibility.current
        val store = remember { context.appGraph.lnReaderPluginStore }
        val scope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }

        val installedPlugins by store.pluginsFlow.collectAsState()
        var repoUrl by remember { mutableStateOf(store.getRepoUrl()) }
        var showRepoDialog by remember { mutableStateOf(false) }
        var searchQuery by remember { mutableStateOf("") }

        var catalog by remember { mutableStateOf<List<LnReaderPluginIndexItem>>(emptyList()) }
        var isLoadingCatalog by remember { mutableStateOf(false) }
        var catalogError by remember { mutableStateOf<String?>(null) }
        var installingIds by remember { mutableStateOf<Set<String>>(emptySet()) }

        fun loadCatalog() {
            scope.launch {
                isLoadingCatalog = true
                catalogError = null
                store.fetchCatalog(repoUrl)
                    .onSuccess { items ->
                        catalog = items
                        isLoadingCatalog = false
                    }
                    .onFailure { err ->
                        catalogError = err.message ?: "Failed to load catalog"
                        isLoadingCatalog = false
                    }
            }
        }

        LaunchedEffect(repoUrl) {
            loadCatalog()
        }

        val installedMap = remember(installedPlugins) {
            installedPlugins.associateBy { it.id }
        }

        val filteredCatalog = remember(catalog, searchQuery) {
            val q = searchQuery.trim()
            if (q.isEmpty()) {
                catalog
            } else {
                catalog.filter {
                    it.name.contains(q, ignoreCase = true) ||
                        it.lang.contains(q, ignoreCase = true) ||
                        it.site.contains(q, ignoreCase = true)
                }
            }
        }

        val filteredInstalled = remember(installedPlugins, searchQuery) {
            val q = searchQuery.trim()
            if (q.isEmpty()) {
                installedPlugins
            } else {
                installedPlugins.filter {
                    it.name.contains(q, ignoreCase = true) ||
                        it.lang.contains(q, ignoreCase = true) ||
                        it.site.contains(q, ignoreCase = true)
                }
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(TLMR.strings.pref_category_novels)) },
                    navigationIcon = {
                        if (backVisibility) {
                            IconButton(onClick = { navigator.pop() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showRepoDialog = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit repository URL")
                        }
                        IconButton(onClick = { loadCatalog() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh catalog")
                        }
                    },
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search novel plugins (name, lang, site)") },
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
                        item(key = "header_installed") {
                            Text(
                                text = "Installed (${filteredInstalled.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(filteredInstalled, key = { "inst_${it.id}" }) { plugin ->
                            InstalledPluginRow(
                                plugin = plugin,
                                onToggle = { enabled -> store.setEnabled(plugin.id, enabled) },
                                onRemove = { store.removePlugin(plugin.id) },
                            )
                        }
                        item(key = "divider_installed") {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }

                    item(key = "header_catalog") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Available Plugins (${filteredCatalog.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (isLoadingCatalog) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                        }
                    }

                    if (catalogError != null && filteredCatalog.isEmpty()) {
                        item(key = "catalog_error") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = catalogError ?: "Failed to load catalog",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(onClick = { loadCatalog() }) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    } else {
                        items(filteredCatalog, key = { "cat_${it.id}" }) { item ->
                            val existing = installedMap[item.id]
                            val isInstalling = item.id in installingIds
                            CatalogPluginRow(
                                item = item,
                                installedVersion = existing?.version,
                                isInstalling = isInstalling,
                                onInstall = {
                                    scope.launch {
                                        installingIds = installingIds + item.id
                                        store.installPlugin(item)
                                            .onSuccess {
                                                snackbarHostState.showSnackbar("Installed ${item.name}")
                                            }
                                            .onFailure { err ->
                                                snackbarHostState.showSnackbar(
                                                    "Install failed: ${err.message ?: "Unknown error"}",
                                                )
                                            }
                                        installingIds = installingIds - item.id
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showRepoDialog) {
            var draftUrl by remember(repoUrl) { mutableStateOf(repoUrl) }
            AlertDialog(
                onDismissRequest = { showRepoDialog = false },
                title = { Text("Plugin Repository URL") },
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
    }
}

@Composable
private fun InstalledPluginRow(
    plugin: InstalledLnReaderPlugin,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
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
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = plugin.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${plugin.lang} • v${plugin.version}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = plugin.enabled,
            onCheckedChange = onToggle,
        )
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Remove plugin",
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun CatalogPluginRow(
    item: LnReaderPluginIndexItem,
    installedVersion: String?,
    isInstalling: Boolean,
    onInstall: () -> Unit,
) {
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
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${item.lang} • v${item.version}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        when {
            isInstalling -> {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            installedVersion == item.version -> {
                FilledTonalButton(onClick = onInstall) {
                    Text("Installed")
                }
            }
            installedVersion != null -> {
                Button(onClick = onInstall) {
                    Text("Update")
                }
            }
            else -> {
                Button(onClick = onInstall) {
                    Text("Install")
                }
            }
        }
    }
}
