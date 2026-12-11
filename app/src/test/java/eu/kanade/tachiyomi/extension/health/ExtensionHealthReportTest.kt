package eu.kanade.tachiyomi.extension.health

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URLDecoder

class ExtensionHealthReportTest {

    private val meta = ReportMeta("1.2.3", 34, "2026-12-11T00:00:00Z")

    private fun result(
        name: String,
        health: Health,
        stage: String? = null,
        error: String? = null,
        kind: String = HealthKind.MANGA,
        pkg: String = "pkg.$name",
    ) = ExtensionResult(kind, pkg, name, "en", false, "1.0", health, stage, error, 1500, "2026-12-11T00:00:00Z")

    private val sample = listOf(
        result("Good", Health.WORKING),
        result("Slow", Health.SLOW, "chapters", "timeout after 20s"),
        result("Cf", Health.CLOUDFLARE, "popular", "Blocked by Cloudflare"),
        result("Bad", Health.BROKEN, "popular", "HTTP error 404"),
        result("Gone", Health.NOT_LOADABLE, "load", "not loaded: Malformed"),
        result("Hidden", Health.SKIPPED, null, "Skipped"),
    )

    @Test
    fun `counts group not-loadable with broken`() {
        val c = ExtensionHealthReport.counts(sample)
        assertEquals(1, c[HealthClassifier.Group.WORKING])
        assertEquals(1, c[HealthClassifier.Group.SLOW])
        assertEquals(1, c[HealthClassifier.Group.CLOUDFLARE])
        assertEquals(2, c[HealthClassifier.Group.BROKEN])
        assertEquals(1, c[HealthClassifier.Group.SKIPPED])
    }

    @Test
    fun `error text loses url queries and local paths`() {
        val e = "HTTP 500 for https://site.example/api/list?token=SECRET&page=1 reading /data/user/0/com.neonmanga.app/files/x.json"
        val clean = ExtensionHealthReport.sanitizeError(e)!!
        assertFalse(clean.contains("SECRET"))
        assertFalse(clean.contains("/data/user"))
        assertTrue(clean.contains("https://site.example/api/list"))
    }

    @Test
    fun `error text is one line and capped`() {
        val clean = ExtensionHealthReport.sanitizeError("a\nb\n" + "x".repeat(500), max = 50)!!
        assertEquals(50, clean.length)
        assertFalse(clean.contains('\n'))
        assertNull(ExtensionHealthReport.sanitizeError("  "))
        assertNull(ExtensionHealthReport.sanitizeError(null))
    }

    @Test
    fun `json holds the app version, api level and the results`() {
        val root = Json.parseToJsonElement(ExtensionHealthReport.json(sample, meta)).jsonObject
        assertEquals("1.2.3", root["app"]!!.jsonObject["version"]!!.jsonPrimitive.content)
        assertEquals(34, root["app"]!!.jsonObject["androidApi"]!!.jsonPrimitive.int)
        assertEquals(6, root["results"]!!.jsonArray.size)
        val bad = root["results"]!!.jsonArray.map { it.jsonObject }.first { it["name"]!!.jsonPrimitive.content == "Bad" }
        assertEquals("BROKEN", bad["health"]!!.jsonPrimitive.content)
        assertEquals("popular", bad["failingStage"]!!.jsonPrimitive.content)
        assertEquals("HTTP error 404", bad["error"]!!.jsonPrimitive.content)
    }

    @Test
    fun `json has no device identifiers`() {
        val text = ExtensionHealthReport.json(sample, meta).lowercase()
        listOf("manufacturer", "model", "serial", "android_id", "imei", "fingerprint").forEach { assertFalse(text.contains(it), it) }
    }

    @Test
    fun `movies are reported as anime`() {
        val json = ExtensionHealthReport.json(listOf(result("M", Health.WORKING, kind = HealthKind.MOVIES)), meta)
        assertTrue(json.contains("\"kind\": \"anime\""))
    }

    @Test
    fun `markdown lists the problems and not the working ones`() {
        val md = ExtensionHealthReport.markdown(sample, meta)
        assertTrue(md.contains("Neon Manga 1.2.3"))
        assertTrue(md.contains("Android API: 34"))
        assertTrue(md.contains("| Bad |"))
        assertTrue(md.contains("| Slow |"))
        assertFalse(md.contains("| Good |"))
        assertFalse(md.contains("Animetail"))
    }

    @Test
    fun `issue url is a new-issue link with the label, title and body`() {
        val url = ExtensionHealthReport.issueUrl("addynoven/NeonManga", sample, meta)
        assertTrue(url.startsWith("https://github.com/addynoven/NeonManga/issues/new?"))
        assertTrue(url.contains("labels=extension-health"))
        val body = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")
        assertTrue(body.contains("[Broken] Bad 1.0 (pkg.Bad) at popular: HTTP error 404"))
        assertTrue(body.contains("attach"))
        assertTrue(URLDecoder.decode(url.substringAfter("&title=").substringBefore("&"), "UTF-8").contains("2 broken of 6"))
    }

    @Test
    fun `issue url is cut to the limit and says how many were left out`() {
        val many = (1..400).map { result("Extension number $it", Health.BROKEN, "popular", "HTTP error 503 service unavailable somewhere") }
        val url = ExtensionHealthReport.issueUrl("addynoven/NeonManga", many, meta, maxLength = 4000)
        assertTrue(url.length <= 4000, "length ${url.length}")
        val body = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")
        assertTrue(Regex("and (\\d+) more, see the attached file").containsMatchIn(body))
        // the counts survive the cut
        assertTrue(body.contains("Broken 400"))
    }

    @Test
    fun `a short list is not cut`() {
        val url = ExtensionHealthReport.issueUrl("addynoven/NeonManga", sample, meta)
        assertTrue(url.length <= ExtensionHealthReport.MAX_URL_LENGTH)
        assertFalse(URLDecoder.decode(url, "UTF-8").contains("more, see the attached file"))
    }

    @Test
    fun `encode uses percent twenty for spaces and escapes reserved characters`() {
        assertEquals("a%20b%26c%3Dd%23", ExtensionHealthReport.encode("a b&c=d#"))
    }
}
