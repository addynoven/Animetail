package eu.kanade.tachiyomi.extension.health

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder

/** What a report says about the app. No device model, no identifiers: only the app version and the Android API level. */
data class ReportMeta(
    val appVersion: String,
    val apiLevel: Int,
    val generatedAt: String,
)

@Serializable
data class ReportEntry(
    val kind: String,
    val pkg: String,
    val name: String,
    val lang: String,
    val version: String,
    val health: String,
    val failingStage: String? = null,
    val error: String? = null,
    val totalMs: Long = 0,
    val sources: List<ReportSource> = emptyList(),
)

@Serializable
data class ReportSource(
    val source: String,
    val lang: String,
    val health: String,
    val failingStage: String? = null,
    val error: String? = null,
)

@Serializable
data class ReportApp(val version: String, val androidApi: Int)

@Serializable
data class ReportDocument(
    val schema: Int = 1,
    val app: ReportApp,
    val generatedAt: String,
    val counts: Map<String, Int>,
    val results: List<ReportEntry>,
)

/**
 * Builds the files a tester shares and the prefilled GitHub issue. The report holds extension names, versions, which
 * call failed and the error text, nothing else: no library, no history, no account, no device identifier.
 */
object ExtensionHealthReport {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    private val urlQuery = Regex("""(https?://[^\s?#"'<>]+)[?#][^\s"'<>]*""")
    private val appPath = Regex("""/(?:data|storage|sdcard|mnt)/[^\s:"'<>)]*""")
    private val whitespace = Regex("""\s+""")

    /** Error text safe to share: query strings and local file paths removed, one line, at most [max] characters. */
    fun sanitizeError(error: String?, max: Int = 200): String? {
        if (error.isNullOrBlank()) return null
        return error
            .replace(urlQuery, "$1")
            .replace(appPath, "<path>")
            .replace(whitespace, " ")
            .trim()
            .take(max)
    }

    fun counts(results: List<ExtensionResult>): Map<HealthClassifier.Group, Int> {
        val byGroup = results.groupingBy { HealthClassifier.groupOf(it.health) }.eachCount()
        return HealthClassifier.Group.entries.associateWith { byGroup[it] ?: 0 }
    }

    fun toEntries(results: List<ExtensionResult>): List<ReportEntry> = results
        .sortedWith(compareBy({ HealthClassifier.groupOf(it.health).ordinal }, { it.name.lowercase() }))
        .map { r ->
            ReportEntry(
                kind = HealthKind.category(r.kind),
                pkg = r.pkg,
                name = r.name,
                lang = r.lang,
                version = r.version,
                health = r.health.name,
                failingStage = r.failingStage,
                error = sanitizeError(r.error),
                totalMs = r.totalMs,
                sources = r.sources.map {
                    ReportSource(it.source, it.lang, it.health.name, it.failingStage, sanitizeError(it.error))
                },
            )
        }

    fun json(results: List<ExtensionResult>, meta: ReportMeta): String {
        val doc = ReportDocument(
            app = ReportApp(meta.appVersion, meta.apiLevel),
            generatedAt = meta.generatedAt,
            counts = counts(results).mapKeys { it.key.name },
            results = toEntries(results),
        )
        return json.encodeToString(doc)
    }

    fun markdown(results: List<ExtensionResult>, meta: ReportMeta): String = buildString {
        appendLine("# Extension health report")
        appendLine()
        appendLine("- App: Neon Manga ${meta.appVersion}")
        appendLine("- Android API: ${meta.apiLevel}")
        appendLine("- Generated: ${meta.generatedAt}")
        appendLine("- Extensions tested: ${results.size}")
        appendLine()
        appendLine(countsLine(results))
        appendLine()
        val entries = toEntries(results)
        for (group in listOf(HealthClassifier.Group.BROKEN, HealthClassifier.Group.CLOUDFLARE, HealthClassifier.Group.SLOW)) {
            val rows = entries.filter { groupOfEntry(it) == group }
            if (rows.isEmpty()) continue
            appendLine("## ${title(group)} (${rows.size})")
            appendLine()
            appendLine("| Extension | Kind | Lang | Version | Package | Failing stage | Error |")
            appendLine("|---|---|---|---|---|---|---|")
            rows.forEach {
                appendLine(
                    "| ${cell(it.name)} | ${it.kind} | ${it.lang} | ${cell(it.version)} | ${it.pkg} | ${it.failingStage.orEmpty()} | ${cell(it.error.orEmpty())} |",
                )
            }
            appendLine()
        }
        appendLine("Working and skipped extensions are listed in the JSON file.")
    }

    /** `Working 120 · Slow 3 · Cloudflare 10 · Broken 25 · Skipped 4` */
    fun countsLine(results: List<ExtensionResult>): String =
        counts(results).entries.joinToString(" · ") { "${title(it.key)} ${it.value}" }

    private fun groupOfEntry(e: ReportEntry) = HealthClassifier.groupOf(Health.valueOf(e.health))

    private fun title(g: HealthClassifier.Group) = when (g) {
        HealthClassifier.Group.WORKING -> "Working"
        HealthClassifier.Group.SLOW -> "Slow"
        HealthClassifier.Group.CLOUDFLARE -> "Cloudflare"
        HealthClassifier.Group.BROKEN -> "Broken"
        HealthClassifier.Group.SKIPPED -> "Skipped"
    }

    private fun cell(s: String) = s.replace("|", "\\|")

    // ---- GitHub issue ------------------------------------------------------------------------------------------

    /** Browsers and GitHub accept long URLs, but proxies and some apps cut them off; stay well under 8 KB. */
    const val MAX_URL_LENGTH = 7000

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun issueTitle(results: List<ExtensionResult>, meta: ReportMeta): String {
        val broken = counts(results)[HealthClassifier.Group.BROKEN] ?: 0
        return "Extension health report (${meta.appVersion}): $broken broken of ${results.size}"
    }

    /** The problem lines of the issue body, one per extension, worst first. */
    fun problemLines(results: List<ExtensionResult>): List<String> =
        toEntries(results)
            .filter { groupOfEntry(it) in PROBLEM_GROUPS }
            .map {
                val tag = title(groupOfEntry(it))
                val where = it.failingStage?.let { s -> " at $s" }.orEmpty()
                val err = it.error?.let { e -> ": ${e.take(100)}" }.orEmpty()
                "- [$tag] ${it.name} ${it.version} (${it.pkg})$where$err"
            }

    fun issueBody(results: List<ExtensionResult>, meta: ReportMeta, lines: List<String>, omitted: Int): String = buildString {
        appendLine("Neon Manga ${meta.appVersion}, Android API ${meta.apiLevel}")
        appendLine()
        appendLine("**Result:** ${countsLine(results)}")
        appendLine()
        if (lines.isNotEmpty()) {
            appendLine("**Broken, Cloudflare and slow extensions:**")
            appendLine()
            lines.forEach { appendLine(it) }
            if (omitted > 0) appendLine("- ...and $omitted more, see the attached file")
            appendLine()
        }
        appendLine("_Please attach the report files (ext-health-report.md and ext-health-report.json) shared from the app._")
    }

    /**
     * A GitHub "new issue" link with the title, a body with the counts and the problem list, and the `extension-health`
     * label. The list is cut so that the whole link stays within [maxLength]; the body then says how many were left out.
     */
    fun issueUrl(
        repo: String,
        results: List<ExtensionResult>,
        meta: ReportMeta,
        maxLength: Int = MAX_URL_LENGTH,
    ): String {
        val title = issueTitle(results, meta)
        val all = problemLines(results)
        fun url(n: Int): String {
            val body = issueBody(results, meta, all.take(n), all.size - n)
            return "https://github.com/$repo/issues/new?labels=extension-health&title=${encode(title)}&body=${encode(body)}"
        }
        // Longest prefix of the list that fits; binary search since each line adds to the length
        var lo = 0
        var hi = all.size
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (url(mid).length <= maxLength) lo = mid else hi = mid - 1
        }
        return url(lo)
    }

    private val PROBLEM_GROUPS = setOf(
        HealthClassifier.Group.BROKEN,
        HealthClassifier.Group.CLOUDFLARE,
        HealthClassifier.Group.SLOW,
    )
}
