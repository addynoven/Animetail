package eu.kanade.tachiyomi.live

import android.content.Context
import android.net.Uri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Headers
import tachiyomi.core.common.util.lang.withIOContext
import java.io.File
import java.security.MessageDigest

data class LiveCatalog(
    val groups: List<LiveChannelGroup>,
    val categories: List<String>,
    val countries: List<String>,
)

/** Downloads, caches and parses playlists, and merges the enabled ones into one channel catalog. */
@Inject
@SingleIn(AppScope::class)
class LiveRepository(
    private val context: Context,
    private val network: NetworkHelper,
    private val store: LiveSourceStore,
) {
    private val cacheDir get() = File(context.cacheDir, "live").also { it.mkdirs() }

    private val _catalog = MutableStateFlow(LiveCatalog(emptyList(), emptyList(), emptyList()))
    val catalog: StateFlow<LiveCatalog> = _catalog.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /**
     * Loads every enabled source (from cache when fresh) and publishes the merged catalog.
     * A failing source records its error and does not block the others.
     */
    suspend fun load(forceRefresh: Boolean = false) = withIOContext {
        _loading.value = true
        try {
            val enabled = store.sources.value.filter { it.enabled }
            val channels = ArrayList<LiveChannel>()
            for (source in enabled) {
                runCatching { loadSource(source, forceRefresh) }
                    .onSuccess { channels += it }
                    .onFailure { e ->
                        store.updateSource(source.id) { it.copy(lastError = e.message ?: e.javaClass.simpleName) }
                    }
            }
            _catalog.value = buildCatalog(channels)
        } finally {
            _loading.value = false
        }
    }

    /** Force-refreshes a single source (used by the sources screen). Returns the channel count. */
    suspend fun refreshSource(source: LiveSource): Result<Int> = withIOContext {
        runCatching { loadSource(source, force = true).size }
            .onFailure { e ->
                store.updateSource(source.id) { it.copy(lastError = e.message ?: e.javaClass.simpleName) }
            }
    }

    fun deleteCache(sourceId: String) {
        File(cacheDir, "$sourceId.m3u").delete()
    }

    private suspend fun loadSource(source: LiveSource, force: Boolean): List<LiveChannel> {
        val file = File(cacheDir, "${source.id}.m3u")
        val stale = !file.exists() || System.currentTimeMillis() - file.lastModified() > CACHE_TTL_MS
        if (source.type == LiveSourceType.M3U_URL && (force || stale)) {
            val headers = Headers.Builder().apply {
                source.userAgent?.let { add("User-Agent", it) }
            }.build()
            val tmp = File(cacheDir, "${source.id}.tmp")
            network.client.newCall(GET(source.url, headers)).awaitSuccess().use { response ->
                response.body.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            }
            file.delete()
            tmp.renameTo(file)
        }

        val parsed = when (source.type) {
            LiveSourceType.M3U_URL -> file.reader().use { M3uParser.parse(it) }

            LiveSourceType.M3U_FILE -> context.contentResolver.openInputStream(Uri.parse(source.url))
                ?.reader()?.use { M3uParser.parse(it) }
                ?: error("Cannot open file")
        }
        if (parsed.channels.isEmpty()) error("No channels found")

        store.updateSource(source.id) {
            it.copy(lastFetchedAt = System.currentTimeMillis(), channelCount = parsed.channels.size, lastError = null)
        }
        return parsed.channels.map { it.toChannel(source.id) }
    }

    private fun ParsedChannel.toChannel(sourceId: String) = LiveChannel(
        key = channelKey(sourceId, tvgId, name, url),
        sourceId = sourceId,
        tvgId = tvgId,
        name = name,
        logo = logo,
        categories = categories,
        country = country,
        url = url,
        headers = headers,
        quality = quality,
        drm = drm,
    )

    private fun buildCatalog(channels: List<LiveChannel>): LiveCatalog {
        // Group streams of the same logical channel: same tvg-id without the feed suffix, else same name.
        val grouped = LinkedHashMap<String, MutableList<LiveChannel>>()
        for (c in channels) {
            val id = c.tvgId?.substringBefore('@')?.lowercase()
            val groupKey = if (id != null) "id:$id" else "name:${c.name.lowercase()}"
            grouped.getOrPut(groupKey) { ArrayList() }.add(c)
        }
        val groups = grouped.values
            .map { list ->
                val sorted = list.sortedBy { qualityRank(it.quality) }
                LiveChannelGroup(sorted.first(), sorted.drop(1))
            }
            .sortedBy { it.channel.name.lowercase() }
        return LiveCatalog(
            groups = groups,
            categories = channels.flatMap { it.categories }.distinct().sorted(),
            countries = channels.mapNotNull { it.country }.distinct().sorted(),
        )
    }

    /** Lower sorts first. Streams without a quality label sit in the middle. */
    private fun qualityRank(quality: String?): Int = when (quality) {
        "4k", "uhd", "2160p" -> 0
        "1080p" -> 1
        "720p" -> 2
        null -> 3
        "576p", "480p" -> 4
        else -> 5
    }

    companion object {
        private const val CACHE_TTL_MS = 12L * 60 * 60 * 1000

        fun channelKey(sourceId: String, tvgId: String?, name: String, url: String): String {
            val basis = tvgId?.takeIf { it.isNotBlank() }?.let { "$sourceId|$it|$url" } ?: "$sourceId|$name|$url"
            val digest = MessageDigest.getInstance("SHA-1").digest(basis.toByteArray())
            return digest.take(10).joinToString("") { "%02x".format(it) }
        }
    }
}
