package eu.kanade.presentation.more.settings.screen.advanced

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.extension.health.ExtensionHealthReport
import eu.kanade.tachiyomi.extension.health.ExtensionHealthReportFiles
import eu.kanade.tachiyomi.extension.health.ExtensionResult
import eu.kanade.tachiyomi.extension.health.HealthClassifier
import eu.kanade.tachiyomi.extension.health.HealthClassifier.Group
import eu.kanade.tachiyomi.extension.health.HealthTarget
import eu.kanade.tachiyomi.util.system.toast
import mihon.core.navigation.LocalNavigator
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

/** Advanced mode only: tests the installed extensions and builds a report for the developers. */
@Composable
fun ExtensionHealthScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<ExtensionHealthViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    var detail by remember { mutableStateOf<ExtensionResult?>(null) }
    var picking by remember { mutableStateOf(false) }

    val visible = remember(state.results, state.filter, state.query) {
        val q = state.query.trim().lowercase()
        state.results
            .filter { state.filter == null || HealthClassifier.groupOf(it.health) == state.filter }
            .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.pkg.lowercase().contains(q) || it.lang.lowercase() == q }
            .groupBy { HealthClassifier.groupOf(it.health) }
    }
    val counts = remember(state.results) { ExtensionHealthReport.counts(state.results) }

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(TLMR.strings.ext_health_title),
                navigateUp = navigator::pop,
                scrollBehavior = it,
            )
        },
    ) { contentPadding ->
        LazyColumn(
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                Text(
                    text = stringResource(TLMR.strings.ext_health_intro),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item { Controls(state, viewModel, onPick = { picking = true }) }
            if (state.results.isEmpty()) {
                item {
                    Text(
                        text = stringResource(TLMR.strings.ext_health_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                item {
                    CountChips(counts, state.filter, viewModel::setFilter)
                }
                item {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::setQuery,
                        singleLine = true,
                        label = { Text(stringResource(TLMR.strings.ext_health_search)) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !state.running,
                                onClick = {
                                    runCatching {
                                        val files = ExtensionHealthReportFiles.write(context, state.results)
                                        context.startActivity(ExtensionHealthReportFiles.shareIntent(context, files))
                                    }.onFailure { context.toast(TLMR.strings.ext_health_report_failed) }
                                },
                            ) { Text(stringResource(TLMR.strings.ext_health_share)) }
                            OutlinedButton(
                                enabled = !state.running,
                                onClick = {
                                    runCatching {
                                        // The files are written too so the share button right after has them ready
                                        ExtensionHealthReportFiles.write(context, state.results)
                                        context.startActivity(ExtensionHealthReportFiles.issueIntent(state.results))
                                    }.onFailure { context.toast(TLMR.strings.ext_health_report_failed) }
                                },
                            ) { Text(stringResource(TLMR.strings.ext_health_report_developers)) }
                        }
                        Text(
                            text = stringResource(TLMR.strings.ext_health_report_privacy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (visible.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(TLMR.strings.ext_health_no_match),
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                Group.entries.forEach { group ->
                    val rows = visible[group].orEmpty().sortedBy { it.name.lowercase() }
                    if (rows.isEmpty()) return@forEach
                    item(key = "header-$group") {
                        Text(
                            text = "${groupTitle(group)} (${rows.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = groupColor(group),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(rows, key = { "${it.kind}:${it.pkg}" }) { r ->
                        ResultRow(r, onClick = { detail = r })
                    }
                }
            }
        }
    }

    detail?.let { r ->
        // Show the latest result of the row, which changes after a retest
        val current = state.results.firstOrNull { it.kind == r.kind && it.pkg == r.pkg } ?: r
        DetailDialog(
            result = current,
            retesting = state.running,
            onRetest = {
                viewModel.retest(current)
                detail = null
            },
            onDismiss = { detail = null },
        )
    }
    if (picking) {
        PickDialog(
            installed = state.installed,
            picked = state.picked,
            onConfirm = {
                viewModel.setPicked(it)
                viewModel.setScope(if (it.isEmpty()) HealthScope.ALL else HealthScope.PICK)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun Controls(state: ExtensionHealthUiState, vm: ExtensionHealthViewModel, onPick: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(TLMR.strings.ext_health_scope), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                HealthScope.ALL to TLMR.strings.ext_health_scope_all,
                HealthScope.MANGA to TLMR.strings.ext_health_scope_manga,
                HealthScope.ANIME to TLMR.strings.ext_health_scope_anime,
                HealthScope.NOVELS to TLMR.strings.ext_health_scope_novels,
            ).forEach { (scope, label) ->
                FilterChip(
                    selected = state.scope == scope,
                    enabled = !state.running,
                    onClick = { vm.setScope(scope) },
                    label = { Text(stringResource(label)) },
                )
            }
            FilterChip(
                selected = state.scope == HealthScope.PICK,
                enabled = !state.running,
                onClick = onPick,
                label = {
                    Text(
                        if (state.scope == HealthScope.PICK) {
                            stringResource(TLMR.strings.ext_health_pick_count, state.picked.size)
                        } else {
                            stringResource(TLMR.strings.ext_health_scope_pick)
                        },
                    )
                },
            )
        }
        Text(
            text = stringResource(TLMR.strings.ext_health_nsfw_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(TLMR.strings.ext_health_wifi_only), modifier = Modifier.weight(1f))
            Switch(checked = state.wifiOnly, enabled = !state.running, onCheckedChange = vm::setWifiOnly)
        }
        if (!state.wifiOnly) {
            Text(
                text = stringResource(TLMR.strings.ext_health_wifi_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(TLMR.strings.ext_health_concurrency), modifier = Modifier.weight(1f))
            TextButton(enabled = !state.running && state.concurrency > 0, onClick = { vm.setConcurrency(state.concurrency - 1) }) { Text("−") }
            Text(
                if (state.concurrency == 0) {
                    stringResource(TLMR.strings.ext_health_concurrency_auto, state.autoConcurrency)
                } else {
                    state.concurrency.toString()
                },
            )
            TextButton(enabled = !state.running, onClick = { vm.setConcurrency(state.concurrency + 1) }) { Text("+") }
        }

        if (state.running) {
            val p = state.progress
            Text(
                if (p.phase == "waiting-wifi") {
                    stringResource(TLMR.strings.ext_health_waiting_wifi)
                } else {
                    stringResource(TLMR.strings.ext_health_running, p.finished, p.total)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            LinearProgressIndicator(
                progress = { if (p.total == 0) 0f else p.finished.toFloat() / p.total },
                modifier = Modifier.fillMaxWidth(),
            )
            p.current?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            OutlinedButton(onClick = vm::cancel) { Text(stringResource(TLMR.strings.ext_health_cancel)) }
        } else {
            if (state.progress.interrupted) {
                Text(stringResource(TLMR.strings.ext_health_stopped), style = MaterialTheme.typography.bodySmall)
            }
            val nothing = state.installed.isEmpty()
            if (nothing) Text(stringResource(TLMR.strings.ext_health_none_installed))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.pendingCount > 0) {
                    Button(enabled = !nothing, onClick = { vm.start(retestAll = false) }) {
                        Text(
                            stringResource(
                                if (state.savedCount > 0) TLMR.strings.ext_health_resume else TLMR.strings.ext_health_start,
                            ) + " (${state.pendingCount})",
                        )
                    }
                }
                if (state.savedCount > 0) {
                    val onAgain = { vm.start(retestAll = true) }
                    val label = stringResource(TLMR.strings.ext_health_test_again)
                    if (state.pendingCount == 0) {
                        Button(onClick = onAgain) { Text(label) }
                    } else {
                        OutlinedButton(onClick = onAgain) { Text(label) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CountChips(counts: Map<Group, Int>, selected: Group?, onSelect: (Group?) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text("${stringResource(TLMR.strings.ext_health_filter_all)} ${counts.values.sum()}") },
        )
        Group.entries.forEach { g ->
            FilterChip(
                selected = selected == g,
                onClick = { onSelect(if (selected == g) null else g) },
                label = { Text("${groupTitle(g)} ${counts[g] ?: 0}", color = groupColor(g)) },
            )
        }
    }
}

@Composable
private fun ResultRow(r: ExtensionResult, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(seconds(r.totalMs), style = MaterialTheme.typography.labelSmall)
        }
        Text(
            "${r.lang.uppercase()} · ${r.version}" + (r.failingStage?.let { " · ${stringResource(TLMR.strings.ext_health_stage, it)}" }.orEmpty()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExtensionHealthReport.sanitizeError(r.error, 120)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = groupColor(HealthClassifier.groupOf(r.health)), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DetailDialog(result: ExtensionResult, retesting: Boolean, onRetest: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(result.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val group = HealthClassifier.groupOf(result.health)
                Text(groupTitle(group), color = groupColor(group), style = MaterialTheme.typography.titleSmall)
                DetailLine(stringResource(TLMR.strings.ext_health_detail_package), result.pkg)
                DetailLine(stringResource(TLMR.strings.ext_health_detail_version), "${result.version} · ${result.lang}")
                DetailLine(stringResource(TLMR.strings.ext_health_detail_time), seconds(result.totalMs))
                result.failingStage?.let { Text(stringResource(TLMR.strings.ext_health_stage, it), style = MaterialTheme.typography.bodyMedium) }
                ExtensionHealthReport.sanitizeError(result.error, 400)?.let {
                    DetailLine(stringResource(TLMR.strings.ext_health_detail_error), it)
                }
                if (result.sources.isNotEmpty()) {
                    Text(stringResource(TLMR.strings.ext_health_detail_sources), style = MaterialTheme.typography.labelLarge)
                    result.sources.forEach { s ->
                        Text(
                            "${s.source} (${s.lang}): ${s.health.name.lowercase()}" +
                                s.stages.joinToString(prefix = " [", postfix = "]") { st -> "${st.stage} ${if (st.ok) "ok" else "fail"} ${seconds(st.ms)}" },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !retesting, onClick = onRetest) { Text(stringResource(TLMR.strings.ext_health_retest)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_ok)) } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PickDialog(installed: List<HealthTarget>, picked: Set<String>, onConfirm: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    var selection by remember { mutableStateOf(picked) }
    var query by remember { mutableStateOf("") }
    val shown = remember(installed, query) {
        installed.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(TLMR.strings.ext_health_pick_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(stringResource(TLMR.strings.ext_health_search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(shown, key = { "${it.kind}:${it.pkg}" }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selection = if (t.pkg in selection) selection - t.pkg else selection + t.pkg
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = t.pkg in selection, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp))
                            Text("${t.name} · ${t.lang.uppercase()}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selection) }) { Text(stringResource(MR.strings.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) } },
    )
}

@Composable
private fun groupTitle(g: Group): String = stringResource(
    when (g) {
        Group.WORKING -> TLMR.strings.ext_health_group_working
        Group.SLOW -> TLMR.strings.ext_health_group_slow
        Group.CLOUDFLARE -> TLMR.strings.ext_health_group_cloudflare
        Group.BROKEN -> TLMR.strings.ext_health_group_broken
        Group.SKIPPED -> TLMR.strings.ext_health_group_skipped
    },
)

@Composable
private fun groupColor(g: Group): Color = when (g) {
    Group.WORKING -> MaterialTheme.colorScheme.primary
    Group.SLOW -> MaterialTheme.colorScheme.tertiary
    Group.CLOUDFLARE -> MaterialTheme.colorScheme.secondary
    Group.BROKEN -> MaterialTheme.colorScheme.error
    Group.SKIPPED -> MaterialTheme.colorScheme.outline
}

private fun seconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000.0)
