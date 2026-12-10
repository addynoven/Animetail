package eu.kanade.tachiyomi.live

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.PreferenceStore
import java.util.UUID

/** Sources, favorites and recently watched channels, kept as JSON in preferences. */
@Inject
@SingleIn(AppScope::class)
class LiveSourceStore(preferenceStore: PreferenceStore) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val sourcesPref = preferenceStore.getString("live_sources_v1", "")
    private val favoritesPref = preferenceStore.getString("live_favorites_v1", "[]")
    private val recentsPref = preferenceStore.getString("live_recents_v1", "[]")

    private val _sources = MutableStateFlow(loadSources())
    val sources: StateFlow<List<LiveSource>> = _sources.asStateFlow()

    private val _favorites = MutableStateFlow(load(favoritesPref.get(), LiveFavorite.serializer()))
    val favorites: StateFlow<List<LiveFavorite>> = _favorites.asStateFlow()

    private val _recents = MutableStateFlow(load(recentsPref.get(), LiveFavorite.serializer()))
    val recents: StateFlow<List<LiveFavorite>> = _recents.asStateFlow()

    private fun <T> load(raw: String, serializer: kotlinx.serialization.KSerializer<T>): List<T> =
        runCatching { json.decodeFromString(ListSerializer(serializer), raw) }.getOrDefault(emptyList())

    private fun loadSources(): List<LiveSource> {
        val raw = sourcesPref.get()
        // First run: seed the defaults. Later runs keep whatever the user did, including removed seeds.
        if (raw.isEmpty()) return DEFAULT_SOURCES.also { persistSources(it) }
        return load(raw, LiveSource.serializer())
    }

    // Only writes the pref. loadSources() runs while _sources is still being constructed,
    // so it must not touch the flow (that was a NullPointerException on first run).
    private fun persistSources(list: List<LiveSource>) {
        sourcesPref.set(json.encodeToString(ListSerializer(LiveSource.serializer()), list))
    }

    private fun saveSources(list: List<LiveSource>) {
        persistSources(list)
        _sources.value = list
    }

    fun addSource(name: String, type: LiveSourceType, url: String, userAgent: String? = null): LiveSource {
        val source = LiveSource(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { url },
            type = type,
            url = url.trim(),
            userAgent = userAgent?.trim()?.takeIf { it.isNotEmpty() },
        )
        saveSources(_sources.value + source)
        return source
    }

    fun updateSource(id: String, transform: (LiveSource) -> LiveSource) {
        saveSources(_sources.value.map { if (it.id == id) transform(it) else it })
    }

    fun setEnabled(id: String, enabled: Boolean) = updateSource(id) { it.copy(enabled = enabled) }

    fun removeSource(id: String) {
        val source = _sources.value.firstOrNull { it.id == id } ?: return
        // Seeds can be turned off but not deleted, so they cannot be lost by accident.
        if (source.seeded) {
            setEnabled(id, false)
        } else {
            saveSources(_sources.value.filterNot { it.id == id })
        }
    }

    /** Re-adds missing seeded sources and re-enables the iptv-org one. */
    fun resetSeeds() {
        val current = _sources.value
        val missing = DEFAULT_SOURCES.filter { seed -> current.none { it.id == seed.id } }
        saveSources(
            current.map { s ->
                DEFAULT_SOURCES.firstOrNull { it.id == s.id }?.let { seed -> s.copy(enabled = seed.enabled) }
                    ?: s
            } +
                missing,
        )
    }

    fun isFavorite(key: String): Boolean = _favorites.value.any { it.key == key }

    fun toggleFavorite(channel: LiveChannel) {
        val current = _favorites.value
        val updated = if (current.any { it.key == channel.key }) {
            current.filterNot { it.key == channel.key }
        } else {
            current + channel.toFavorite()
        }
        _favorites.value = updated
        favoritesPref.set(json.encodeToString(ListSerializer(LiveFavorite.serializer()), updated))
    }

    fun addRecent(channel: LiveChannel) {
        val updated = (listOf(channel.toFavorite()) + _recents.value.filterNot { it.key == channel.key })
            .take(MAX_RECENTS)
        _recents.value = updated
        recentsPref.set(json.encodeToString(ListSerializer(LiveFavorite.serializer()), updated))
    }

    fun clearRecents() {
        _recents.value = emptyList()
        recentsPref.set("[]")
    }

    private fun LiveChannel.toFavorite() = LiveFavorite(key, name, logo, url, headers)

    companion object {
        const val MAX_RECENTS = 20
        const val IPTV_ORG_ID = "iptv-org-all"
        const val FREE_TV_ID = "free-tv"

        val DEFAULT_SOURCES = listOf(
            LiveSource(
                id = IPTV_ORG_ID,
                name = "iptv-org - All channels",
                type = LiveSourceType.M3U_URL,
                url = "https://iptv-org.github.io/iptv/index.m3u",
                enabled = true,
                seeded = true,
            ),
            LiveSource(
                id = FREE_TV_ID,
                name = "Free-TV/IPTV",
                type = LiveSourceType.M3U_URL,
                url = "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
                enabled = false,
                seeded = true,
            ),
        )
    }
}
