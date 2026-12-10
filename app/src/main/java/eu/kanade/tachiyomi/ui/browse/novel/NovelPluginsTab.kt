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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import eu.kanade.presentation.components.TabContent
import kotlinx.coroutines.launch
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.NovelStoresRoute
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun novelPluginsTab(): TabContent {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<NovelPluginsViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }

    val entries = remember(state) { state.entries() }
    val updatable = remember(entries) { entries.filter { it.hasUpdate }.distinctBy { it.item.id } }

    return TabContent(
        titleRes = TLMR.strings.label_novel_plugins,
        badgeNumber = updatable.size.takeIf { it > 0 },
        actions = buildList {
            add(
                AppBar.Action(
                    title = stringResource(MR.strings.action_webview_refresh),
                    icon = MaterialSymbols.Rounded.Refresh,
                    onClick = { viewModel.refresh() },
                ),
            )
            if (updatable.isNotEmpty()) {
                add(
                    AppBar.OverflowAction(
                        title = stringResource(TLMR.strings.novel_plugins_update_all, updatable.size),
                        onClick = { viewModel.updateAll(updatable) },
                    ),
                )
            }
            add(
                AppBar.OverflowAction(
                    title = stringResource(TLMR.strings.label_novel_stores),
                    onClick = { navigator.push(NovelStoresRoute) },
                ),
            )
        },
        content = { contentPadding, snackbarHostState ->
            val q = searchQuery.trim()
            val installed = remember(state.installed, q) {
                if (q.isEmpty()) {
                    state.installed
                } else {
                    state.installed.filter {
                        it.name.contains(q, true) || it.lang.contains(q, true) || it.site.contains(q, true)
                    }
                }
            }
            val available = remember(entries, q) {
                if (q.isEmpty()) {
                    entries
                } else {
                    entries.filter {
                        it.item.name.contains(q, true) || it.item.lang.contains(q, true) ||
                            it.item.site.contains(q, true)
                    }
                }
            }
            val showStoreNames = state.stores.count { it.enabled } > 1
            val scope = rememberCoroutineScope()
            val installedFormat = stringResource(TLMR.strings.novel_plugins_installed_toast, "%s")
            val failedFormat = stringResource(TLMR.strings.novel_plugins_install_failed, "%s")

            Column(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(TLMR.strings.novel_plugins_search)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )

                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (installed.isNotEmpty()) {
                        item(key = "inst_hdr") {
                            SectionHeader(stringResource(TLMR.strings.novel_plugins_installed_header, installed.size))
                        }
                        items(installed, key = { "inst_${it.id}" }) { plugin ->
                            NovelInstalledPluginRow(
                                plugin = plugin,
                                onToggle = { viewModel.setPluginEnabled(plugin.id, it) },
                                onUninstall = { viewModel.uninstall(plugin.id) },
                            )
                        }
                        item(key = "inst_div") { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }
                    }

                    item(key = "cat_hdr") {
                        SectionHeader(
                            text = stringResource(TLMR.strings.novel_plugins_available_header, available.size),
                            loading = state.isLoading,
                        )
                    }

                    if (state.stores.none { it.enabled }) {
                        item(key = "no_stores") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(TLMR.strings.novel_stores_empty))
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(onClick = { navigator.push(NovelStoresRoute) }) {
                                        Text(stringResource(TLMR.strings.label_novel_stores))
                                    }
                                }
                            }
                        }
                    }

                    items(state.failures, key = { "err_${it.first.url}" }) { (store, message) ->
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(
                                text = stringResource(TLMR.strings.novel_stores_load_failed, message),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(text = store.name, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { viewModel.refreshStore(store.url) }) {
                                Text(stringResource(MR.strings.action_retry))
                            }
                        }
                    }

                    items(available, key = { "cat_${it.store.url}_${it.item.id}" }) { entry ->
                        NovelStorePluginRow(
                            entry = entry,
                            isInstalling = entry.item.id in state.installing,
                            showStoreName = showStoreNames,
                            onInstall = {
                                viewModel.install(entry) { result ->
                                    val message = result.fold(
                                        onSuccess = { installedFormat.format(entry.item.name) },
                                        onFailure = { failedFormat.format(it.message ?: it.javaClass.simpleName) },
                                    )
                                    scope.launch { snackbarHostState.showSnackbar(message) }
                                }
                            },
                            onUninstall = { viewModel.uninstall(entry.item.id) },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun SectionHeader(text: String, loading: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}
