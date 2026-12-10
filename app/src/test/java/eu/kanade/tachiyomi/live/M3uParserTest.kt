package eu.kanade.tachiyomi.live

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.StringReader

class M3uParserTest {

    private fun parse(text: String) = M3uParser.parse(StringReader(text))

    @Test
    fun `parses iptv-org style entry with headers and multiple categories`() {
        val playlist = parse(
            """
            #EXTM3U x-tvg-url="https://epg.example/us/guide.xml.gz"
            #EXTINF:-1 tvg-id="00sReplay.us@SD" tvg-logo="https://img/logo.png" group-title="Entertainment;Family;General",00s Replay (720p)
            #EXTVLCOPT:http-referrer=http://www.radio2m.ma/
            #EXTVLCOPT:http-user-agent=Mozilla/5.0 Test
            https://example.com/stream.m3u8
            """.trimIndent(),
        )
        assertEquals(listOf("https://epg.example/us/guide.xml.gz"), playlist.epgUrls)
        val c = playlist.channels.single()
        assertEquals("00s Replay", c.name)
        assertEquals("720p", c.quality)
        assertEquals("US", c.country)
        assertEquals(listOf("Entertainment", "Family", "General"), c.categories)
        assertEquals("http://www.radio2m.ma/", c.headers["Referer"])
        assertEquals("Mozilla/5.0 Test", c.headers["User-Agent"])
        assertEquals("https://img/logo.png", c.logo)
    }

    @Test
    fun `name with comma inside quoted attribute`() {
        val c = parse(
            "#EXTM3U\n#EXTINF:-1 tvg-name=\"A, B\" group-title=\"News\",Real Name\nhttp://x/y.ts\n",
        ).channels.single()
        assertEquals("Real Name", c.name)
        assertEquals(listOf("News"), c.categories)
    }

    @Test
    fun `free-tv style uses tvg-country`() {
        val c = parse(
            "#EXTM3U\n#EXTINF:-1 tvg-name=\"Kanali 7\" tvg-id=\"Kanali7.al\" tvg-country=\"AL\" group-title=\"Albania\",Kanali 7 Ⓢ\nhttps://a/b.m3u8",
        ).channels.single()
        assertEquals("Kanali 7", c.name)
        assertEquals("AL", c.country)
    }

    @Test
    fun `hostile input is skipped without crashing`() {
        val playlist = parse(
            "﻿#EXTM3U\r\n#EXTINF:-1,No url follows\r\n#EXTINF:-1,Second\r\nnot-a-url\r\n" +
                "#EXTINF:-1,Good\r\nhttps://ok/live.m3u8\r\n\r\ngarbage line\r\n",
        )
        assertEquals(listOf("Good"), playlist.channels.map { it.name })
    }

    @Test
    fun `kodiprop license marks drm`() {
        val c = parse(
            "#EXTM3U\n#EXTINF:-1,Prot\n#KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha\nhttps://x/m.mpd",
        ).channels.single()
        assertTrue(c.drm)
    }

    @Test
    fun `country from tvg id`() {
        assertEquals("US", M3uParser.countryFromTvgId("ABC.us@HD"))
        assertNull(M3uParser.countryFromTvgId("noSuffix"))
        assertNull(M3uParser.countryFromTvgId(null))
    }
}
