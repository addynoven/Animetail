package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.category.components.CategoryFloatingActionButton
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.novel.LnReaderPluginStore
import eu.kanade.tachiyomi.source.novel.NovelPluginStore
import eu.kanade.tachiyomi.source.novel.NovelStoreCatalog
import eu.kanade.tachiyomi.util.system.copyToClipboard
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.NovelStorePluginsRoute
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.ContentCopy
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Visibility
import mihon.icons.materialsymbols.rounded.VisibilityOff
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.util.plus

/** Settings → Browse → Novel plugin stores: add, remove, enable and browse LNReader plugin repositories. */
@Composable
fun NovelStoresScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<NovelStoresViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                navigateUp = navigator::pop,
                title = stringResource(TLMR.strings.label_novel_stores),
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Refresh,
                            contentDescription = stringResource(MR.strings.action_webview_refresh),
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            CategoryFloatingActionButton(
                lazyListState = lazyListState,
                onCreate = { viewModel.showDialog(NovelStoreDialog.Create()) },
            )
        },
    ) { paddingValues ->
        if (state.stores.isEmpty()) {
            EmptyScreen(TLMR.strings.novel_stores_empty, modifier = Modifier.padding(paddingValues))
            return@Scaffold
        }
        LazyColumn(
            state = lazyListState,
            contentPadding = paddingValues + topSmallPaddingValues +
                PaddingValues(horizontal = MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            items(state.stores, key = { it.url }) { store ->
                NovelStoreItem(
                    modifier = Modifier.animateItem(),
                    store = store,
                    catalog = state.catalogs[store.url],
                    onClick = { navigator.push(NovelStorePluginsRoute(store.url)) },
                    onCopy = { context.copyToClipboard(store.url, store.url) },
                    onToggleEnabled = { viewModel.setEnabled(store.url, !store.enabled) },
                    onDelete = { viewModel.showDialog(NovelStoreDialog.Delete(store)) },
                )
            }
        }
    }

    when (val dialog = state.dialog) {
        null -> {}

        is NovelStoreDialog.Create -> NovelStoreCreateDialog(
            onDismissRequest = viewModel::dismissDialog,
            onCreate = viewModel::createStore,
            storeUrls = state.stores.map { it.url }.toSet(),
            processing = dialog.processing,
            errorMessage = dialog.errorMessage,
        )

        is NovelStoreDialog.Delete -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            title = { Text(stringResource(TLMR.strings.novel_stores_delete_title)) },
            text = {
                Text(stringResource(TLMR.strings.novel_stores_delete_body, dialog.store.name, dialog.store.url))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteStore(dialog.store.url)
                        viewModel.dismissDialog()
                    },
                ) { Text(stringResource(MR.strings.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDialog) { Text(stringResource(MR.strings.action_cancel)) }
            },
        )
    }
}

@Composable
private fun NovelStoreItem(
    store: NovelPluginStore,
    catalog: NovelStoreCatalog?,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val disabled = !store.enabled
    ElevatedCard(modifier = modifier.clickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(start = MaterialTheme.padding.medium)) {
            Image(
                bitmap = ImageBitmap.imageResource(id = R.mipmap.extension),
                contentDescription = null,
                alpha = if (disabled) 0.4f else 1f,
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .align(Alignment.CenterVertically),
            )
            Column {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = MaterialTheme.padding.medium,
                            top = MaterialTheme.padding.medium,
                            end = MaterialTheme.padding.medium,
                        ),
                ) {
                    Text(
                        text = store.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalContentColor.current.let { if (disabled) it.copy(alpha = 0.6f) else it },
                        textDecoration = TextDecoration.LineThrough.takeIf { disabled },
                    )
                    Text(
                        text = store.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val status = when (catalog) {
                        is NovelStoreCatalog.Loaded -> pluralStringResource(
                            TLMR.plurals.novel_store_plugin_count,
                            catalog.plugins.size,
                            catalog.plugins.size,
                        )

                        is NovelStoreCatalog.Failed -> stringResource(
                            TLMR.strings.novel_stores_load_failed,
                            catalog.message,
                        )

                        NovelStoreCatalog.Loading -> stringResource(TLMR.strings.novel_stores_loading)

                        null -> null
                    }
                    if (status != null && !disabled) {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (catalog is NovelStoreCatalog.Failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onCopy) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.ContentCopy,
                            contentDescription = stringResource(MR.strings.action_copy_to_clipboard),
                        )
                    }
                    IconButton(onClick = onToggleEnabled) {
                        Icon(
                            imageVector = if (disabled) {
                                MaterialSymbols.Rounded.VisibilityOff
                            } else {
                                MaterialSymbols.Rounded.Visibility
                            },
                            contentDescription = stringResource(MR.strings.action_disable),
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Delete,
                            contentDescription = stringResource(MR.strings.action_delete),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelStoreCreateDialog(
    onDismissRequest: () -> Unit,
    onCreate: (String) -> Unit,
    storeUrls: Set<String>,
    processing: Boolean,
    errorMessage: String?,
) {
    val state = rememberTextFieldState()
    val alreadyExists = state.text.toString().trim() in storeUrls
    val focusRequester = remember { FocusRequester() }

    val error = when {
        alreadyExists || errorMessage == LnReaderPluginStore.ALREADY_EXISTS ->
            stringResource(TLMR.strings.novel_stores_already_exists)

        errorMessage == LnReaderPluginStore.INVALID_URL -> stringResource(TLMR.strings.novel_stores_invalid_url)

        errorMessage == LnReaderPluginStore.NO_PLUGINS -> stringResource(TLMR.strings.novel_stores_no_plugins)

        errorMessage != null -> errorMessage

        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(TLMR.strings.novel_stores_add_title)) },
        text = {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                state = state,
                label = { Text(stringResource(TLMR.strings.novel_stores_url_label)) },
                supportingText = { Text(error ?: stringResource(MR.strings.information_required_plain)) },
                isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(state.text.toString()) },
                enabled = !processing && state.text.isNotBlank() && !alreadyExists,
            ) {
                Text(
                    stringResource(
                        if (processing) TLMR.strings.novel_stores_processing else MR.strings.action_add,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_cancel)) }
        },
    )

    LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
}
