package eu.kanade.tachiyomi.live

import kotlinx.serialization.Serializable

enum class LiveSourceType { M3U_URL, M3U_FILE }

@Serializable
data class LiveSource(
    val id: String,
    val name: String,
    val type: LiveSourceType,
    /** http(s) URL for [LiveSourceType.M3U_URL], a content:// uri for [LiveSourceType.M3U_FILE]. */
    val url: String,
    val userAgent: String? = null,
    val enabled: Boolean = true,
    val seeded: Boolean = false,
    val lastFetchedAt: Long = 0,
    val channelCount: Int = 0,
    val lastError: String? = null,
)

@Serializable
data class LiveChannel(
    val key: String,
    val sourceId: String,
    val tvgId: String?,
    val name: String,
    val logo: String?,
    val categories: List<String>,
    val country: String?,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val quality: String? = null,
    val drm: Boolean = false,
)

/** One logical channel; [alternates] are other streams of it, tried when the main one fails. */
data class LiveChannelGroup(
    val channel: LiveChannel,
    val alternates: List<LiveChannel>,
) {
    val key: String get() = channel.key
    val all: List<LiveChannel> get() = listOf(channel) + alternates
}

@Serializable
data class LiveFavorite(
    val key: String,
    val name: String,
    val logo: String?,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

data class ParsedPlaylist(
    val channels: List<ParsedChannel>,
    val epgUrls: List<String>,
)

data class ParsedChannel(
    val tvgId: String?,
    val name: String,
    val logo: String?,
    val categories: List<String>,
    val country: String?,
    val url: String,
    val headers: Map<String, String>,
    val quality: String?,
    val drm: Boolean,
)
