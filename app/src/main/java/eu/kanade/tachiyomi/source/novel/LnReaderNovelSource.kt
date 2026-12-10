package eu.kanade.tachiyomi.source.novel

import android.content.Context
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.Request
import okhttp3.Response
import tachiyomi.core.common.util.lang.withIOContext

class LnReaderNovelSource(
    val plugin: InstalledLnReaderPlugin,
    private val context: Context,
) : HttpSource(), NovelSource {

    override val id: Long = sourceIdFor(plugin.id)

    override val name: String = plugin.name

    override val baseUrl: String = plugin.site.trimEnd('/')

    override val lang: String = mapLang(plugin.lang)

    override val supportsLatest: Boolean = true

    private val runner by lazy { LnReaderWebViewRunner(context, client) }

    override suspend fun getPopularManga(page: Int): MangasPage = withIOContext {
        val items = runner.popularNovels(plugin.script, page)
        MangasPage(items.map(::toSManga), hasNextPage = items.isNotEmpty())
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage = withIOContext {
        val items = runner.latestNovels(plugin.script, page)
        MangasPage(items.map(::toSManga), hasNextPage = items.isNotEmpty())
    }

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage = withIOContext {
        val items = if (query.isBlank()) {
            runner.popularNovels(plugin.script, page)
        } else {
            runner.searchNovels(plugin.script, query, page)
        }
        MangasPage(items.map(::toSManga), hasNextPage = items.isNotEmpty())
    }

    override suspend fun getMangaDetails(manga: SManga): SManga = withIOContext {
        val details = runner.parseNovel(plugin.script, normalizePath(manga.url))
        SManga.create().apply {
            title = details.name.ifBlank { manga.title }
            thumbnail_url = details.cover?.let(::resolveUrl) ?: manga.thumbnail_url
            author = details.author
            artist = details.artist ?: details.author
            description = details.summary
            genre = details.genres
            status = when (details.status?.lowercase()) {
                "ongoing" -> SManga.ONGOING
                "completed", "publishing finished" -> SManga.COMPLETED
                "licensed" -> SManga.LICENSED
                "cancelled" -> SManga.CANCELLED
                "on hiatus" -> SManga.ON_HIATUS
                else -> SManga.UNKNOWN
            }
        }
    }

    override suspend fun getChapterList(manga: SManga): List<SChapter> = withIOContext {
        val details = runner.parseNovel(plugin.script, normalizePath(manga.url))
        details.chapters.reversed().mapIndexed { idx, ch ->
            SChapter.create().apply {
                name = ch.name.ifBlank { "Chapter ${details.chapters.size - idx}" }
                url = normalizePath(ch.path)
                chapter_number = ch.chapterNumber ?: (details.chapters.size - idx).toFloat()
            }
        }
    }

    override suspend fun getChapterText(chapter: SChapter): String = withIOContext {
        runner.parseChapter(plugin.script, normalizePath(chapter.url))
    }

    override fun chapterPageParse(response: Response): SChapter =
        throw UnsupportedOperationException("Not used")

    override fun popularMangaRequest(page: Int): Request = throw UnsupportedOperationException("Handled in suspend")
    override fun popularMangaParse(response: Response): MangasPage = throw UnsupportedOperationException("Handled in suspend")
    override fun latestUpdatesRequest(page: Int): Request = throw UnsupportedOperationException("Handled in suspend")
    override fun latestUpdatesParse(response: Response): MangasPage = throw UnsupportedOperationException("Handled in suspend")
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = throw UnsupportedOperationException("Handled in suspend")
    override fun searchMangaParse(response: Response): MangasPage = throw UnsupportedOperationException("Handled in suspend")
    override fun mangaDetailsParse(response: Response): SManga = throw UnsupportedOperationException("Handled in suspend")
    override fun chapterListParse(response: Response): List<SChapter> = throw UnsupportedOperationException("Handled in suspend")
    override fun pageListParse(response: Response): List<Page> = emptyList()
    override fun imageUrlParse(response: Response): String = ""

    private fun toSManga(item: LnNovelItem): SManga = SManga.create().apply {
        title = item.name
        url = normalizePath(item.path)
        thumbnail_url = item.cover?.let(::resolveUrl)
    }

    /** Plugins concatenate site + path, so a relative path needs its leading slash (novgo returns none). */
    private fun normalizePath(path: String): String =
        if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("/")) path else "/$path"

    private fun resolveUrl(raw: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        return "$baseUrl/${raw.trimStart('/')}"
    }

    companion object {
        private const val LNREADER_ID_MASK = 0x4C4E000000000000L

        fun sourceIdFor(pluginId: String): Long =
            LNREADER_ID_MASK or (pluginId.hashCode().toLong() and 0x7FFFFFFFL)

        fun isLnReaderId(id: Long): Boolean = (id and -0x1000000000000L) == LNREADER_ID_MASK

        private fun mapLang(raw: String): String {
            val l = raw.lowercase()
            return when {
                "english" in l || l == "en" -> "en"
                "spanish" in l || "español" in l -> "es"
                "indonesian" in l || "indonesia" in l -> "id"
                "portuguese" in l || "português" in l -> "pt"
                "russian" in l || "русский" in l -> "ru"
                "french" in l || "français" in l -> "fr"
                "arabic" in l || "العربية" in l -> "ar"
                "chinese" in l || "中文" in l -> "zh"
                "japanese" in l || "日本語" in l -> "ja"
                "korean" in l || "한국어" in l -> "ko"
                else -> "all"
            }
        }
    }
}
