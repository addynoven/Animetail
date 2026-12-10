package eu.kanade.tachiyomi.source.novel

import kotlinx.serialization.Serializable

@Serializable
data class LnReaderPluginIndexItem(
    val id: String,
    val name: String,
    val site: String = "",
    val lang: String = "English",
    val version: String = "1.0.0",
    val url: String,
    val iconUrl: String? = null,
)

@Serializable
data class InstalledLnReaderPlugin(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    val url: String,
    val iconUrl: String? = null,
    val script: String,
    val enabled: Boolean = true,
    /** Index URL of the store this plugin was installed from; blank for plugins installed before stores existed. */
    val storeUrl: String = "",
)

/** A user-managed LNReader plugin repository (a `plugins.min.json` index). */
@Serializable
data class NovelPluginStore(
    val url: String,
    val name: String,
    val enabled: Boolean = true,
)

sealed interface NovelStoreCatalog {
    data object Loading : NovelStoreCatalog
    data class Loaded(val plugins: List<LnReaderPluginIndexItem>) : NovelStoreCatalog
    data class Failed(val message: String) : NovelStoreCatalog
}

@Serializable
data class LnNovelItem(
    val name: String = "",
    val path: String = "",
    val cover: String? = null,
)

@Serializable
data class LnChapterItem(
    val name: String = "",
    val path: String = "",
    val releaseTime: String? = null,
    val chapterNumber: Float? = null,
)

@Serializable
data class LnNovelDetails(
    val path: String = "",
    val name: String = "",
    val cover: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String? = null,
    val genres: String? = null,
    val chapters: List<LnChapterItem> = emptyList(),
)
