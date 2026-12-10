package eu.kanade.tachiyomi.ui.simple

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.domain.ui.model.ContentKind
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.util.formattedMessage
import mihon.core.navigation.AnimeRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction

@Composable
fun SimpleSearchScreen(initialQuery: String) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val viewModel = metroViewModel<SimpleSearchViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(initialQuery) }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) viewModel.search(initialQuery)
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { navigator.pop() }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(MR.strings.action_bar_up_description),
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text(stringResource(TLMR.strings.simple_search_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.search(text) }),
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                state.error != null -> EmptyScreen(
                    message = with(context) { state.error!!.formattedMessage },
                    actions = listOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.action_retry,
                            icon = Icons.Outlined.Refresh,
                            onClick = { viewModel.retrySources() },
                        ),
                    ),
                )

                state.noSources || (state.sourcesDown && state.hits.isEmpty()) -> EmptyScreen(
                    message = stringResource(TLMR.strings.simple_no_sources),
                    actions = listOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.action_retry,
                            icon = Icons.Outlined.Refresh,
                            onClick = { viewModel.retrySources() },
                        ),
                    ),
                )

                state.isEmpty -> EmptyScreen(message = stringResource(TLMR.strings.plain_error_not_found))

                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(state.hits, key = { "${it.kind}/${it.sourceName}/${it.title}" }) { hit ->
                        val kindLabel = stringResource(
                            when (hit.kind) {
                                ContentKind.NOVELS -> TLMR.strings.simple_kind_novel
                                ContentKind.ANIME -> TLMR.strings.simple_kind_video
                                else -> TLMR.strings.simple_kind_manga
                            },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .clickable {
                                    when (val entry = hit.entry) {
                                        is SimpleEntry.MangaEntry -> navigator.push(MangaRoute(entry.manga.id, true))
                                        is SimpleEntry.AnimeEntry -> navigator.push(AnimeRoute(entry.anime.id, true))
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val cover = when (val entry = hit.entry) {
                                is SimpleEntry.MangaEntry -> MangaCover(
                                    mangaId = entry.manga.id,
                                    sourceId = entry.manga.source,
                                    isMangaFavorite = entry.manga.favorite,
                                    url = entry.manga.thumbnailUrl,
                                    lastModified = entry.manga.coverLastModified,
                                )
                                is SimpleEntry.AnimeEntry -> AnimeCover(
                                    animeId = entry.anime.id,
                                    sourceId = entry.anime.source,
                                    isAnimeFavorite = entry.anime.favorite,
                                    url = entry.anime.thumbnailUrl,
                                    lastModified = entry.anime.coverLastModified,
                                )
                            }
                            ItemCover.Book(modifier = Modifier.height(80.dp), data = cover)
                            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(
                                    text = hit.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                )
                                Text(
                                    text = stringResource(TLMR.strings.simple_from_source, hit.sourceName, kindLabel),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
