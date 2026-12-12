package eu.kanade.presentation.entries

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mihon.core.navigation.GlobalAnimeSearchRoute
import mihon.core.navigation.GlobalMangaSearchRoute
import mihon.core.navigation.LocalNavigator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus

private data class RecommendedEntry(
    val id: Int,
    val title: String,
    val coverUrl: String?,
    val score: Int?,
    /** The romaji title when the shown one is the English one: both are tried when looking the entry up. */
    val altTitles: List<String> = emptyList(),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecommendsScreen(
    title: String,
    isManga: Boolean,
) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // One tap opens the entry: the title is looked up in the user's sources. This is the tapped tile's id.
    var resolving by remember { mutableStateOf<Int?>(null) }
    var items by remember(title, isManga) { mutableStateOf<List<RecommendedEntry>?>(null) }

    LaunchedEffect(title, isManga) {
        items = fetchAniListRecommendations(title, isManga)
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(TLMR.strings.label_recommendations),
                subtitle = title,
                navigateUp = navigator::pop,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        val list = items
        when {
            list == null -> LoadingScreen(modifier = Modifier.padding(contentPadding))
            list.isEmpty() -> EmptyScreen(
                message = stringResource(TLMR.strings.recommendations_empty),
                modifier = Modifier.padding(contentPadding),
            )
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 110.dp),
                    contentPadding = contentPadding + PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { entry ->
                        val loading = resolving == entry.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (resolving == null) {
                                            scope.launch {
                                                resolving = entry.id
                                                try {
                                                    navigator.openRecommendation(
                                                        context = context,
                                                        titles = listOf(entry.title) + entry.altTitles,
                                                        anime = !isManga,
                                                    )
                                                } finally {
                                                    resolving = null
                                                }
                                            }
                                        }
                                    },
                                    // Long press: pick the match yourself in the global search.
                                    onLongClick = {
                                        navigator.push(
                                            if (isManga) {
                                                GlobalMangaSearchRoute(searchQuery = entry.title)
                                            } else {
                                                GlobalAnimeSearchRoute(searchQuery = entry.title)
                                            },
                                        )
                                    },
                                ),
                        ) {
                            Card(shape = MaterialTheme.shapes.small) {
                                Box(contentAlignment = Alignment.Center) {
                                    AsyncImage(
                                        model = entry.coverUrl,
                                        contentDescription = entry.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(2f / 3f)
                                            .alpha(if (loading) 0.4f else 1f),
                                    )
                                    if (loading) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                                    }
                                }
                            }
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            if (entry.score != null) {
                                Text(
                                    text = "${entry.score}%",
                                    style = MaterialTheme.typography.labelSmall,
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

private suspend fun fetchAniListRecommendations(
    title: String,
    isManga: Boolean,
): List<RecommendedEntry> = withContext(Dispatchers.IO) {
    runCatching {
        val query = """
            query (${"$"}search: String, ${"$"}type: MediaType) {
              Media(search: ${"$"}search, type: ${"$"}type) {
                recommendations(sort: RATING_DESC, perPage: 25) {
                  nodes {
                    mediaRecommendation {
                      id
                      title {
                        english
                        romaji
                      }
                      coverImage {
                        large
                      }
                      averageScore
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val payload = buildJsonObject {
            put("query", query)
            put(
                "variables",
                buildJsonObject {
                    put("search", title)
                    put("type", if (isManga) "MANGA" else "ANIME")
                },
            )
        }.toString()
        val client = OkHttpClient()
        val request = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        val body = client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            resp.body.string()
        }
        val root = Json.parseToJsonElement(body).jsonObject
        val nodes = root["data"]?.jsonObject
            ?.get("Media")?.jsonObject
            ?.get("recommendations")?.jsonObject
            ?.get("nodes")?.jsonArray
            ?: return@runCatching emptyList()

        nodes.mapNotNull { node ->
            val rec = node.jsonObject["mediaRecommendation"]?.jsonObject ?: return@mapNotNull null
            val id = rec["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val titleObj = rec["title"]?.jsonObject
            val english = titleObj?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val romaji = titleObj?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val recTitle = english ?: romaji ?: return@mapNotNull null
            val cover = rec["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.content
            val score = rec["averageScore"]?.jsonPrimitive?.intOrNull
            RecommendedEntry(
                id = id,
                title = recTitle,
                coverUrl = cover,
                score = score,
                altTitles = listOfNotNull(romaji.takeIf { it != recTitle }),
            )
        }
    }.getOrDefault(emptyList())
}
