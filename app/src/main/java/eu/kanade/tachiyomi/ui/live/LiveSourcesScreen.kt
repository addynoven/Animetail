package eu.kanade.tachiyomi.ui.live

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.live.LiveSource
import eu.kanade.tachiyomi.live.LiveSourceType
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/** Manage playlist sources: add (URL or file), enable, refresh, remove. */
@Composable
fun LiveSourcesScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val graph = context.appGraph
    val store = remember { graph.liveSourceStore }
    val repository = remember { graph.liveRepository }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val sources by store.sources.collectAsState()
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(setOf<String>()) }

    fun refresh(source: LiveSource) {
        scope.launch {
            refreshing = refreshing + source.id
            repository.refreshSource(source).onFailure {
                snackbar.showSnackbar(
                    context.stringResource(TLMR.strings.live_refresh_failed, it.message ?: "error"),
                )
            }
            refreshing = refreshing - source.id
        }
    }

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(TLMR.strings.live_manage_sources),
                navigateUp = navigator::pop,
                actions = {
                    TextButton(onClick = { store.resetSeeds() }) {
                        Text(stringResource(TLMR.strings.live_reset_defaults))
                    }
                },
                scrollBehavior = it,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Default.Add, contentDescription = stringResource(TLMR.strings.live_add_source))
            }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding)) {
            item {
                Text(
                    stringResource(TLMR.strings.live_sources_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(sources, key = { it.id }) { source ->
                SourceRow(
                    source = source,
                    refreshing = source.id in refreshing,
                    onToggle = { store.setEnabled(source.id, it) },
                    onRefresh = { refresh(source) },
                    onRemove = {
                        repository.deleteCache(source.id)
                        store.removeSource(source.id)
                    },
                )
            }
        }
    }

    if (showAdd) {
        AddSourceDialog(
            onDismiss = { showAdd = false },
            onAdd = { name, type, url, ua ->
                showAdd = false
                val source = store.addSource(name, type, url, ua)
                refresh(source)
            },
        )
    }
}

@Composable
private fun SourceRow(
    source: LiveSource,
    refreshing: Boolean,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                source.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            val tag = when {
                source.seeded -> stringResource(TLMR.strings.live_source_default)
                source.type == LiveSourceType.M3U_FILE -> stringResource(TLMR.strings.live_source_file)
                else -> "M3U"
            }
            val summary = if (source.lastFetchedAt == 0L) {
                stringResource(TLMR.strings.live_never_updated)
            } else {
                stringResource(
                    TLMR.strings.live_source_summary,
                    source.channelCount,
                    DateUtils.getRelativeTimeSpanString(source.lastFetchedAt).toString(),
                )
            }
            Text(
                "$tag · $summary",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            source.lastError?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onRefresh, enabled = !refreshing && source.enabled) {
            Icon(Icons.Default.Refresh, contentDescription = stringResource(TLMR.strings.live_refresh))
        }
        if (!source.seeded) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(TLMR.strings.live_remove))
            }
        }
        Switch(checked = source.enabled, onCheckedChange = onToggle)
    }
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, type: LiveSourceType, url: String, userAgent: String?) -> Unit,
) {
    val context = LocalContext.current
    var fromFile by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var userAgent by rememberSaveable { mutableStateOf("") }
    var fileUri by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            fileUri = uri.toString()
            if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        }
    }

    val urlValid = url.trim().toUri().let { it.scheme == "http" || it.scheme == "https" } && url.trim().length > 8
    val canAdd = if (fromFile) fileUri != null else urlValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(TLMR.strings.live_add_source)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !fromFile,
                        onClick = { fromFile = false },
                        label = { Text(stringResource(TLMR.strings.live_add_from_url)) },
                    )
                    FilterChip(
                        selected = fromFile,
                        onClick = { fromFile = true },
                        label = { Text(stringResource(TLMR.strings.live_add_from_file)) },
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(TLMR.strings.live_source_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (fromFile) {
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                        Text(
                            stringResource(
                                if (fileUri == null) TLMR.strings.live_pick_file else TLMR.strings.live_file_selected,
                            ),
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text(stringResource(TLMR.strings.live_source_url)) },
                        isError = url.isNotBlank() && !urlValid,
                        supportingText = {
                            if (url.isNotBlank() && !urlValid) Text(stringResource(TLMR.strings.live_invalid_url))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        label = { Text(stringResource(TLMR.strings.live_source_user_agent)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canAdd,
                onClick = {
                    if (fromFile) {
                        onAdd(name, LiveSourceType.M3U_FILE, fileUri!!, null)
                    } else {
                        onAdd(name, LiveSourceType.M3U_URL, url, userAgent)
                    }
                },
            ) { Text(stringResource(TLMR.strings.live_add_source)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel)) }
        },
    )
}
