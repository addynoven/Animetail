package eu.kanade.domain.ui.defaults

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The list of sources Simple mode installs and falls back between, per content type.
 *
 * Shipped in `assets/default-sources.json`, refreshed from `config/default-sources.json` in the repo.
 * The config can only name extensions by package (they are then looked up in the extension stores the app
 * already trusts), never an APK URL.
 *
 * Kill switch: `content.<key>.enabled`. `content.anime.enabled = false` also turns `movies` off, since both
 * ride on the anime tick.
 */
@Serializable
data class DefaultSourcesConfig(
    val schema: Int = 1,
    /** Bumped on every change of the source list: the highest revision wins, so an old cached copy never beats a newer built-in one. */
    val revision: Int = 0,
    val minAppVersionCode: Long = 0,
    val ttlHours: Int = 12,
    /** Entry ids that must never be installed or kept active. */
    val blocked: List<String> = emptyList(),
    val content: Map<String, ContentConfig> = emptyMap(),
) {
    /** The entries of [key] that may be used right now, in fallback order. */
    fun entries(key: String): List<ManagedEntry> {
        val c = content[key] ?: return emptyList()
        if (!c.enabled) return emptyList()
        if (key == KEY_MOVIES && content[KEY_ANIME]?.enabled == false) return emptyList()
        return c.entries.filter { it.id !in blocked }
    }

    fun activeCount(key: String): Int = (content[key]?.activeCount ?: 1).coerceAtLeast(1)

    companion object {
        const val KEY_MANGA = "manga"
        const val KEY_ANIME = "anime"
        const val KEY_MOVIES = "movies"
        const val KEY_NOVELS = "novels"
        const val SCHEMA = 1
        const val EXTENSION_PREFIX = "eu.kanade.tachiyomi."

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * Parses and validates [text]. Returns null when it is not usable (bad JSON, other schema, needs a newer
         * app), so the caller keeps its cached or built-in copy. Invalid entries are dropped, not fatal.
         */
        fun parse(text: String, appVersionCode: Long): DefaultSourcesConfig? {
            val raw = runCatching { json.decodeFromString<DefaultSourcesConfig>(text) }.getOrNull() ?: return null
            if (raw.schema != SCHEMA) return null
            if (raw.minAppVersionCode > appVersionCode) return null
            val cleaned = raw.content.mapValues { (_, c) ->
                c.copy(entries = c.entries.filter { it.isValid() }.distinctBy { it.id })
            }
            return raw.copy(content = cleaned, ttlHours = raw.ttlHours.coerceIn(1, 24 * 14))
        }

        /** Highest revision wins; on a tie remote beats cached beats built-in. Each is already validated (null when it was not). */
        fun choose(
            builtIn: DefaultSourcesConfig,
            cached: DefaultSourcesConfig?,
            remote: DefaultSourcesConfig?,
        ): DefaultSourcesConfig = listOfNotNull(remote, cached, builtIn).maxByOrNull { it.revision } ?: builtIn
    }
}

@Serializable
data class ContentConfig(
    val enabled: Boolean = true,
    /** How many of the first non-dead entries are kept installed at once. */
    val activeCount: Int = 1,
    val entries: List<ManagedEntry> = emptyList(),
)

@Serializable
data class ManagedEntry(
    val id: String,
    val name: String = "",
    /** `manga`, `anime` or `novel`. */
    val kind: String,
    /** Extension package (manga, anime) or plugin id (novel). */
    val pkg: String = "",
) {
    fun isValid(): Boolean = id.isNotBlank() && when (kind) {
        KIND_MANGA -> pkg.startsWith(DefaultSourcesConfig.EXTENSION_PREFIX + "extension.")
        KIND_ANIME -> pkg.startsWith(DefaultSourcesConfig.EXTENSION_PREFIX + "animeextension.")
        KIND_NOVEL -> pkg.isNotBlank() && pkg.none { it == '/' || it == ' ' }
        else -> false
    }

    companion object {
        const val KIND_MANGA = "manga"
        const val KIND_ANIME = "anime"
        const val KIND_NOVEL = "novel"
    }
}
