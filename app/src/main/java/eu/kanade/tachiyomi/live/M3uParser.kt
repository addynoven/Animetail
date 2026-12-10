package eu.kanade.tachiyomi.live

import java.io.BufferedReader
import java.io.Reader

/** Line based M3U/M3U8 playlist parser with the IPTV extensions (tvg-*, EXTVLCOPT, EXTHTTP, KODIPROP). */
object M3uParser {

    private val attrRegex = Regex("""([\w-]+)\s*=\s*"([^"]*)"""")
    private val qualityRegex = Regex("""\s*[(\[]\s*(\d{3,4}p|4k|uhd)\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val markerRegex = Regex("""\s*(Ⓢ|Ⓖ|\[(?:Geo-blocked|Not 24/7)])""")

    fun parse(reader: Reader): ParsedPlaylist {
        val channels = ArrayList<ParsedChannel>()
        var epg: List<String> = emptyList()

        var pendingInfo: String? = null
        var headers = LinkedHashMap<String, String>()
        var drm = false
        var group: String? = null

        BufferedReader(reader).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim().removePrefix("")
                if (line.isEmpty()) continue
                when {
                    line.startsWith("#EXTM3U", true) -> {
                        val attrs = attributes(line)
                        val tvg = attrs["x-tvg-url"] ?: attrs["url-tvg"]
                        epg = tvg?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                    }

                    line.startsWith("#EXTINF", true) -> {
                        // A new EXTINF without a URL line in between replaces the old one.
                        pendingInfo = line
                        headers = LinkedHashMap()
                        drm = false
                    }

                    line.startsWith("#EXTGRP:", true) -> group = line.substringAfter(':').trim()

                    line.startsWith("#EXTVLCOPT:", true) -> {
                        val opt = line.substringAfter(':')
                        val name = opt.substringBefore('=').trim().lowercase()
                        val value = opt.substringAfter('=', "").trim()
                        when (name) {
                            "http-user-agent" -> headers["User-Agent"] = value
                            "http-referrer", "http-referer" -> headers["Referer"] = value
                            "http-origin" -> headers["Origin"] = value
                        }
                    }

                    line.startsWith("#EXTHTTP:", true) -> {
                        // {"cookie":"..","User-Agent":".."} - read flat string pairs only
                        Regex(""""([^"]+)"\s*:\s*"([^"]*)"""").findAll(line.substringAfter(':')).forEach {
                            headers[canonicalHeader(it.groupValues[1])] = it.groupValues[2]
                        }
                    }

                    line.startsWith("#KODIPROP:", true) -> {
                        if (line.contains("license", true) || line.contains("drm", true)) drm = true
                    }

                    line.startsWith("#") -> Unit

                    else -> {
                        val info = pendingInfo
                        if (info != null) {
                            buildChannel(info, line, headers, drm, group)?.let(channels::add)
                        }
                        pendingInfo = null
                        headers = LinkedHashMap()
                        drm = false
                        group = null
                    }
                }
            }
        }
        return ParsedPlaylist(channels, epg)
    }

    private fun canonicalHeader(name: String): String = when (name.lowercase()) {
        "user-agent" -> "User-Agent"
        "referer", "referrer" -> "Referer"
        "origin" -> "Origin"
        "cookie" -> "Cookie"
        else -> name
    }

    private fun attributes(line: String): Map<String, String> =
        attrRegex.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    /** The display name is the text after the first comma that is outside quotes. */
    private fun displayName(info: String): String {
        var inQuotes = false
        for (i in info.indices) {
            when (info[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) return info.substring(i + 1).trim()
            }
        }
        return ""
    }

    private fun buildChannel(
        info: String,
        url: String,
        headers: Map<String, String>,
        drm: Boolean,
        extGroup: String?,
    ): ParsedChannel? {
        val lower = url.lowercase()
        if (!(
                lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("rtmp") ||
                    lower.startsWith("rtsp") || lower.startsWith("udp://")
                )
        ) {
            return null
        }
        val attrs = attributes(info)
        var name = displayName(info).ifBlank { attrs["tvg-name"].orEmpty() }
        if (name.isBlank()) name = url

        var quality: String? = null
        qualityRegex.find(name)?.let {
            quality = it.groupValues[1].lowercase()
            name = name.replace(it.value, "")
        }
        name = name.replace(markerRegex, "").trim().ifBlank { url }

        val tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
        val groupTitle = (attrs["group-title"] ?: extGroup).orEmpty()
        val categories = groupTitle.split(';').map { it.trim() }.filter { it.isNotEmpty() }

        val country = attrs["tvg-country"]?.takeIf { it.isNotBlank() }?.substringBefore(';')?.uppercase()
            ?: countryFromTvgId(tvgId)

        return ParsedChannel(
            tvgId = tvgId,
            name = name,
            logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
            categories = categories,
            country = country,
            url = url,
            headers = headers,
            quality = quality,
            drm = drm,
        )
    }

    /** iptv-org ids look like `ChannelId.us@SD`; the country is the suffix of the channel part. */
    fun countryFromTvgId(tvgId: String?): String? {
        val channel = tvgId?.substringBefore('@') ?: return null
        val suffix = channel.substringAfterLast('.', "")
        return suffix.takeIf { it.length == 2 && it.all(Char::isLetter) }?.uppercase()
    }
}
