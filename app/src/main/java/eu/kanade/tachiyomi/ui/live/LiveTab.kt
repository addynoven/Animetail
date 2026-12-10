package eu.kanade.tachiyomi.ui.live

import android.content.ClipData
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.live.LiveCatalog
import eu.kanade.tachiyomi.live.LiveChannel
import eu.kanade.tachiyomi.live.LiveChannelGroup
import eu.kanade.tachiyomi.live.LiveFavorite
import eu.kanade.tachiyomi.ui.player.PlayerActivity
import eu.kanade.tachiyomi.ui.player.network.NetworkStreamRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

/** The three library-like views of the Live tab. */
private enum class LiveView { All, Favorites, Recent }

/** The Live sub-tab: searchable, filterable channel list from the enabled playlists. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveTab(
    contentPadding: PaddingValues,
    onOpenSources: () -> Unit,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val store = remember { graph.liveSourceStore }
    val repository = remember { graph.liveRepository }

    val scope = rememberCoroutineScope()
    val catalog by repository.catalog.collectAsState()
    val loading by repository.loading.collectAsState()
    val sources by store.sources.collectAsState()
    val favorites by store.favorites.collectAsState()
    val recents by store.recents.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var view by rememberSaveable { mutableStateOf(LiveView.All) }

    // Reload whenever the set of enabled sources changes (also covers the first open).
    val enabledKey = sources.filter { it.enabled }.joinToString { it.id + it.url }
    LaunchedEffect(enabledKey) { repository.load() }

    val favoriteKeys = remember(favorites) { favorites.map { it.key }.toSet() }
    val filtered by produceState(
        emptyList<LiveChannelGroup>(),
        catalog, query, category, country, view, favorites, recents,
    ) {
        value = withContext(Dispatchers.Default) {
            val q = query.trim().lowercase()
            val byKey = catalog.groups.associateBy { it.key }
            val base = when (view) {
                LiveView.Favorites ->
                    favorites.map { fav -> byKey[fav.key] ?: LiveChannelGroup(fav.toChannel(), emptyList()) }
                LiveView.Recent ->
                    recents.map { fav -> byKey[fav.key] ?: LiveChannelGroup(fav.toChannel(), emptyList()) }
                LiveView.All -> catalog.groups
            }
            base.filter { g ->
                val c = g.channel
                (q.isEmpty() || c.name.lowercase().contains(q) || c.categories.any { it.lowercase().contains(q) }) &&
                    (category == null || c.categories.contains(category)) &&
                    (country == null || c.country == country)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        var moreMenu by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(TLMR.strings.live_search)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { moreMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(TLMR.strings.live_more))
                }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(TLMR.strings.live_refresh)) },
                        onClick = {
                            moreMenu = false
                            scope.launch { repository.load(forceRefresh = true) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(TLMR.strings.label_live_playlists)) },
                        onClick = {
                            moreMenu = false
                            onOpenSources()
                        },
                    )
                    if (view == LiveView.Recent && recents.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(TLMR.strings.live_clear_recent)) },
                            onClick = {
                                moreMenu = false
                                store.clearRecents()
                            },
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = view == LiveView.All,
                onClick = { view = LiveView.All },
                label = { Text(stringResource(TLMR.strings.live_all)) },
            )
            FilterChip(
                selected = view == LiveView.Favorites,
                onClick = { view = LiveView.Favorites },
                label = { Text(stringResource(TLMR.strings.live_favorites)) },
            )
            FilterChip(
                selected = view == LiveView.Recent,
                onClick = { view = LiveView.Recent },
                label = { Text(stringResource(TLMR.strings.live_recent)) },
            )
            FilterMenuChip(
                label = category ?: stringResource(TLMR.strings.live_category),
                selected = category != null,
                options = catalog.categories,
                optionLabel = { it },
                onSelected = { category = it },
            )
            FilterMenuChip(
                label = country?.let { countryLabel(it) } ?: stringResource(TLMR.strings.live_country),
                selected = country != null,
                options = catalog.countries,
                optionLabel = { countryLabel(it) },
                onSelected = { country = it },
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                sources.none { it.enabled } && view == LiveView.All -> EmptyState(
                    text = stringResource(TLMR.strings.live_no_sources),
                    action = stringResource(TLMR.strings.label_live_playlists),
                    onAction = onOpenSources,
                )
                loading && catalog.groups.isEmpty() && view == LiveView.All -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                filtered.isEmpty() && !loading -> when (view) {
                    LiveView.Favorites -> EmptyHint(stringResource(TLMR.strings.live_no_favorites))
                    LiveView.Recent -> EmptyHint(stringResource(TLMR.strings.live_no_recent))
                    LiveView.All -> EmptyState(
                        text = stringResource(TLMR.strings.live_no_results),
                        action = stringResource(TLMR.strings.label_live_playlists),
                        onAction = onOpenSources,
                    )
                }
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filtered, key = { it.key }) { group ->
                        ChannelRow(group, favoriteKeys.contains(group.key), store::toggleFavorite) { ch ->
                            play(context, ch, store::addRecent)
                        }
                    }
                }
            }
        }
    }
}

private fun LiveFavorite.toChannel() = LiveChannel(
    key = key,
    sourceId = "",
    tvgId = null,
    name = name,
    logo = logo,
    categories = emptyList(),
    country = null,
    url = url,
    headers = headers,
)

private fun play(context: android.content.Context, channel: LiveChannel, onPlayed: (LiveChannel) -> Unit) {
    if (channel.drm) return
    onPlayed(channel)
    val request = NetworkStreamRequest(
        url = channel.url,
        title = channel.name,
        headers = channel.headers.map { NetworkStreamRequest.NetworkHeader(it.key, it.value) },
    )
    context.startActivity(PlayerActivity.newStreamIntent(context, request))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(
    group: LiveChannelGroup,
    isFavorite: Boolean,
    onToggleFavorite: (LiveChannel) -> Unit,
    onPlay: (LiveChannel) -> Unit,
) {
    val context = LocalContext.current
    val channel = group.channel
    var menu by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = { onPlay(channel) }, onLongClick = { menu = true })
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (channel.logo != null) {
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(channel.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                val subtitle = buildList {
                    channel.country?.let { add(countryLabel(it)) }
                    if (channel.categories.isNotEmpty()) add(channel.categories.joinToString(", "))
                    channel.quality?.let { add(it) }
                }.joinToString(" · ")
                val shown = if (channel.drm) stringResource(TLMR.strings.live_drm_unsupported) else subtitle
                if (shown.isNotEmpty()) {
                    Text(
                        shown,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { onToggleFavorite(channel) }, modifier = Modifier.size(40.dp)) {
                Icon(
                    if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(
                        if (isFavorite) TLMR.strings.live_remove_favorite else TLMR.strings.live_add_favorite,
                    ),
                    modifier = Modifier.size(20.dp),
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (isFavorite) TLMR.strings.live_remove_favorite else TLMR.strings.live_add_favorite,
                        ),
                    )
                },
                onClick = { menu = false; onToggleFavorite(channel) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(TLMR.strings.live_copy_url)) },
                onClick = {
                    menu = false
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(channel.name, channel.url))
                },
            )
            group.alternates.forEachIndexed { i, alt ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(TLMR.strings.live_alternate_stream, i + 2) +
                                (alt.quality?.let { " ($it)" } ?: ""),
                        )
                    },
                    onClick = { menu = false; onPlay(alt) },
                )
            }
        }
    }
}

@Composable
private fun FilterMenuChip(
    label: String,
    selected: Boolean,
    options: List<String>,
    optionLabel: (String) -> String,
    onSelected: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = selected, onClick = { open = true }, label = { Text(label, maxLines = 1) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(TLMR.strings.live_all)) },
                onClick = { open = false; onSelected(null) },
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = { open = false; onSelected(option) },
                )
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyState(text: String, action: String, onAction: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onAction) { Text(action) }
    }
}

/** "🇮🇳 India" from an ISO 3166 alpha-2 code. */
internal fun countryLabel(code: String): String {
    if (code.length != 2) return code
    val flag = code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    val name = Locale("", code).displayCountry.ifBlank { code }
    return "$flag $name"
}
