package eu.kanade.presentation.entries

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.ui.browse.smartsearch.recommendationLongPressRoute
import eu.kanade.tachiyomi.ui.browse.smartsearch.recommendationTapRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecommendsScreen(
    title: String,
    isManga: Boolean,
    sourceId: Long? = null,
) {
    val navigator = LocalNavigator.current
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
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    // The title is looked up in the source of the entry this was opened from.
                                    onClick = {
                                        navigator.push(
                                            recommendationTapRoute(entry.title, !isManga, !isManga, sourceId),
                                        )
                                    },
                                    // Long press: choose the source yourself.
                                    onLongClick = {
                                        navigator.push(recommendationLongPressRoute(entry.title, !isManga))
                                    },
                                ),
                        ) {
                            Card(shape = MaterialTheme.shapes.small) {
                                AsyncImage(
                                    model = entry.coverUrl,
                                    contentDescription = entry.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(2f / 3f),
                                )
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
            val recTitle = titleObj?.get("english")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: titleObj?.get("romaji")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val cover = rec["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.content
            val score = rec["averageScore"]?.jsonPrimitive?.intOrNull
            RecommendedEntry(id = id, title = recTitle, coverUrl = cover, score = score)
        }
    }.getOrDefault(emptyList())
}
