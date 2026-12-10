package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.source.novel.NovelStoreCatalog
import eu.kanade.tachiyomi.ui.browse.novel.NovelPluginsViewModel
import eu.kanade.tachiyomi.ui.browse.novel.NovelStorePluginRow
import kotlinx.coroutines.launch
import mihon.core.navigation.LocalNavigator
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

/** Plugins offered by one store, with install / update / uninstall. */
@Composable
fun NovelStorePluginsScreen(storeUrl: String) {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<NovelPluginsViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }

    val store = state.stores.firstOrNull { it.url == storeUrl }
    val catalog = state.catalog(storeUrl)
    val installedFormat = stringResource(TLMR.strings.novel_plugins_installed_toast, "%s")
    val failedFormat = stringResource(TLMR.strings.novel_plugins_install_failed, "%s")

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                navigateUp = navigator::pop,
                title = store?.name ?: storeUrl,
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = { viewModel.refreshStore(storeUrl) }) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Refresh,
                            contentDescription = stringResource(MR.strings.action_webview_refresh),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { paddingValues ->
        when (catalog) {
            null, NovelStoreCatalog.Loading -> LoadingScreen(Modifier.padding(paddingValues))

            is NovelStoreCatalog.Failed -> Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(TLMR.strings.novel_stores_load_failed, catalog.message),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = { viewModel.refreshStore(storeUrl) }) {
                        Text(stringResource(MR.strings.action_retry))
                    }
                }
            }

            is NovelStoreCatalog.Loaded -> {
                val q = query.trim()
                val entries = remember(state, q) {
                    state.entries(storeUrl).filter {
                        q.isEmpty() || it.item.name.contains(q, true) || it.item.lang.contains(q, true) ||
                            it.item.site.contains(q, true)
                    }
                }
                Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(TLMR.strings.novel_plugins_search)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    if (entries.isEmpty()) {
                        EmptyScreen(TLMR.strings.novel_plugins_empty)
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(entries, key = { it.item.id }) { entry ->
                                NovelStorePluginRow(
                                    entry = entry,
                                    isInstalling = entry.item.id in state.installing,
                                    showStoreName = false,
                                    onInstall = {
                                        viewModel.install(entry) { result ->
                                            val message = result.fold(
                                                onSuccess = { installedFormat.format(entry.item.name) },
                                                onFailure = {
                                                    failedFormat.format(it.message ?: it.javaClass.simpleName)
                                                },
                                            )
                                            scope.launch { snackbarHostState.showSnackbar(message) }
                                        }
                                    },
                                    onUninstall = { viewModel.uninstall(entry.item.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
