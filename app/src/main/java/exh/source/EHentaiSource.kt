package exh.source

import android.net.Uri
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import okhttp3.Headers
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class EHentaiSource(
    private val exhentai: Boolean,
    private val exhPreferences: ExhPreferences,
) : HttpSource() {

    override val id: Long = if (exhentai) EXHENTAI_SOURCE_ID else EHENTAI_SOURCE_ID

    override val name: String = if (exhentai) "ExHentai" else "E-Hentai"

    override val baseUrl: String = if (exhentai) "https://exhentai.org" else "https://e-hentai.org"

    override val lang: String = "all"

    override val supportsLatest: Boolean = true

    override fun headersBuilder(): Headers.Builder {
        val builder = super.headersBuilder()
        val cookies = mutableListOf("nw=1")
        val memberId = exhPreferences.ipbMemberId().get()
        val passHash = exhPreferences.ipbPassHash().get()
        val igneous = exhPreferences.igneous().get()
        if (memberId.isNotBlank() && passHash.isNotBlank()) {
            cookies += "ipb_member_id=$memberId"
            cookies += "ipb_pass_hash=$passHash"
            if (igneous.isNotBlank()) {
                cookies += "igneous=$igneous"
            }
        }
        val quality = exhPreferences.imageQuality().get()
        val useHah = if (exhPreferences.useHentaiAtHome().get()) "1" else "0"
        val uconfigParts = mutableListOf("uh=$useHah")
        if (quality != "auto") {
            uconfigParts += "xr=$quality"
        }
        cookies += "uconfig=${uconfigParts.joinToString("-")}"
        builder.set("Cookie", cookies.joinToString("; "))
        return builder
    }

    override fun popularMangaRequest(page: Int): Request {
        return GET("$baseUrl/popular?page=${page - 1}", headers)
    }

    override fun popularMangaParse(response: Response): MangasPage = parseGalleryList(response.asJsoup())

    override fun latestUpdatesRequest(page: Int): Request {
        return GET("$baseUrl/?page=${page - 1}", headers)
    }

    override fun latestUpdatesParse(response: Response): MangasPage = parseGalleryList(response.asJsoup())

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val uri = Uri.parse(baseUrl).buildUpon()
        uri.appendQueryParameter("page", (page - 1).toString())

        if (query.isNotBlank()) {
            uri.appendQueryParameter("f_search", query.trim())
        }

        var disabledCatsMask = 0
        var hasCategorySelection = false
        filters.forEach { filter ->
            when (filter) {
                is CategoryGroup -> {
                    hasCategorySelection = true
                    filter.state.forEach { cat ->
                        if (!cat.state) {
                            disabledCatsMask = disabledCatsMask or cat.bit
                        }
                    }
                }
                is MinRatingFilter -> {
                    if (filter.state > 0) {
                        uri.appendQueryParameter("f_sr", "on")
                        uri.appendQueryParameter("f_srdd", (filter.state + 1).toString())
                    }
                }
                else -> {}
            }
        }
        if (hasCategorySelection && disabledCatsMask != 0) {
            uri.appendQueryParameter("f_cats", disabledCatsMask.toString())
        }

        return GET(uri.toString(), headers)
    }

    override fun searchMangaParse(response: Response): MangasPage = parseGalleryList(response.asJsoup())

    private fun parseGalleryList(document: Document): MangasPage {
        val entries = mutableListOf<SManga>()

        // Extended / Minimal / Compact table layouts
        val tableRows = document.select("table.itg > tbody > tr")
        if (tableRows.isNotEmpty()) {
            tableRows.forEach { row ->
                val link = row.selectFirst(".glname a, .gl3c a, .gl3m a, .gl3e a") ?: return@forEach
                val title = link.selectFirst(".glink")?.text()?.trim()
                    ?: link.text().trim()
                val href = link.attr("href")
                val thumb = row.selectFirst(".glthumb img, .gl2m img, .gl1e img")
                entries += SManga.create().apply {
                    this.title = title
                    setUrlWithoutDomain(href)
                    thumbnail_url = thumb?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                }
            }
        } else {
            // Thumbnail grid layout
            document.select(".itg .gl1t").forEach { card ->
                val link = card.selectFirst("a") ?: return@forEach
                val title = card.selectFirst(".gl4t, .glink")?.text()?.trim() ?: link.text().trim()
                val thumb = card.selectFirst("img")
                entries += SManga.create().apply {
                    this.title = title
                    setUrlWithoutDomain(link.attr("href"))
                    thumbnail_url = thumb?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                }
            }
        }

        val hasNextPage = document.selectFirst("table.ptt td.ptds + td:not(.ptdd) a, a#dnext") != null
        return MangasPage(entries, hasNextPage)
    }

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        val title = document.selectFirst("#gj")?.text()?.trim()?.ifBlank { null }
            ?: document.selectFirst("#gn")?.text()?.trim()
            ?: "Gallery"

        val coverStyle = document.selectFirst("#gd1 > div")?.attr("style").orEmpty()
        val coverUrl = COVER_REGEX.find(coverStyle)?.groupValues?.getOrNull(1)
            ?: document.selectFirst("#gd1 img")?.attr("src")

        val uploader = document.selectFirst("#gdn a")?.text()?.trim()

        val tags = mutableListOf<String>()
        document.select("#taglist tr").forEach { row ->
            val ns = row.selectFirst("td.tc")?.text()?.trim()?.removeSuffix(":").orEmpty()
            row.select("td:nth-child(2) a").forEach { tagEl ->
                val tag = tagEl.text().trim()
                if (tag.isNotBlank()) {
                    tags += if (ns.isNotBlank()) "$ns:$tag" else tag
                }
            }
        }

        val infoLines = mutableListOf<String>()
        document.selectFirst("#gdc a, #gdc div")?.text()?.trim()?.takeIf { it.isNotBlank() }?.let {
            infoLines += "Category: $it"
        }
        document.select("#gdd tr").forEach { row ->
            val key = row.selectFirst("td.gdt1")?.text()?.trim().orEmpty()
            val value = row.selectFirst("td.gdt2")?.text()?.trim().orEmpty()
            if (key.isNotBlank() && value.isNotBlank()) {
                infoLines += "$key $value"
            }
        }
        document.selectFirst("#rating_label")?.text()?.trim()?.takeIf { it.isNotBlank() }?.let {
            infoLines += it
        }

        return SManga.create().apply {
            this.title = title
            author = uploader
            artist = uploader
            thumbnail_url = coverUrl
            status = SManga.COMPLETED
            genre = tags.joinToString(", ")
            description = infoLines.joinToString("\n")
        }
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        val postedText = document.select("#gdd tr")
            .firstOrNull { it.selectFirst("td.gdt1")?.text()?.contains("Posted", ignoreCase = true) == true }
            ?.selectFirst("td.gdt2")
            ?.text()
            ?.trim()

        val uploadDate = postedText?.let {
            runCatching { POSTED_DATE_FORMAT.parse(it)?.time }.getOrNull()
        } ?: 0L

        val path = response.request.url.encodedPath
        return listOf(
            SChapter.create().apply {
                name = "Gallery"
                url = path
                chapter_number = 1f
                date_upload = uploadDate
            },
        )
    }

    override fun chapterPageParse(response: Response): SChapter =
        throw UnsupportedOperationException("Not used")

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val firstDoc = client.newCall(pageListRequest(chapter)).awaitSuccess().asJsoup()
        val pages = parseGalleryPageLinks(firstDoc).toMutableList()

        val totalPages = firstDoc.select("table.ptt td a")
            .mapNotNull { it.text().trim().toIntOrNull() }
            .maxOrNull() ?: 1

        for (pageNum in 1 until totalPages) {
            val nextUrl = "$baseUrl${chapter.url}?p=$pageNum"
            val doc = client.newCall(GET(nextUrl, headers)).awaitSuccess().asJsoup()
            pages += parseGalleryPageLinks(doc)
        }

        return pages.mapIndexed { index, url ->
            Page(index, url)
        }
    }

    override fun pageListParse(response: Response): List<Page> {
        return parseGalleryPageLinks(response.asJsoup()).mapIndexed { index, url ->
            Page(index, url)
        }
    }

    private fun parseGalleryPageLinks(document: Document): List<String> {
        return document.select("#gdt a[href*='/s/']").mapNotNull { el ->
            el.attr("href").takeIf { it.isNotBlank() }
        }
    }

    override fun imageUrlParse(response: Response): String {
        val document = response.asJsoup()
        if (exhPreferences.useOriginalImages().get()) {
            val fullUrl = document.selectFirst("#i6 a[href*='fullimg']")?.attr("href")
            if (!fullUrl.isNullOrBlank()) return fullUrl
        }
        return document.selectFirst("#img")?.attr("src")
            ?: throw IllegalStateException("Could not find image URL on page")
    }

    override fun getFilterList(): FilterList = FilterList(
        Filter.Header("Categories"),
        CategoryGroup(
            listOf(
                CategoryFilter("Doujinshi", 2),
                CategoryFilter("Manga", 4),
                CategoryFilter("Artist CG", 8),
                CategoryFilter("Game CG", 16),
                CategoryFilter("Western", 512),
                CategoryFilter("Non-H", 256),
                CategoryFilter("Image Set", 32),
                CategoryFilter("Cosplay", 64),
                CategoryFilter("Asian Porn", 128),
                CategoryFilter("Misc", 1),
            ),
        ),
        MinRatingFilter(),
    )

    private class CategoryFilter(name: String, val bit: Int) : Filter.CheckBox(name, true)
    private class CategoryGroup(categories: List<CategoryFilter>) : Filter.Group<CategoryFilter>("Categories", categories)
    private class MinRatingFilter : Filter.Select<String>(
        "Minimum Rating",
        arrayOf("Any", "2 stars", "3 stars", "4 stars", "5 stars"),
    )

    companion object {
        const val EHENTAI_SOURCE_ID = 6907L
        const val EXHENTAI_SOURCE_ID = 6908L

        private val COVER_REGEX = Regex("""url\(([^)]+)\)""")
        private val POSTED_DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
}
