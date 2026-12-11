package eu.kanade.tachiyomi.extension.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import eu.kanade.tachiyomi.BuildConfig
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.tail.TLMR
import java.io.File
import java.time.Instant

/** Writes the report files into the app's cache and hands them to the share sheet or the browser. */
object ExtensionHealthReportFiles {

    const val REPO = "addynoven/NeonManga"
    private const val MD_NAME = "ext-health-report.md"
    private const val JSON_NAME = "ext-health-report.json"

    fun meta() = ReportMeta(
        appVersion = BuildConfig.VERSION_NAME,
        apiLevel = Build.VERSION.SDK_INT,
        generatedAt = Instant.now().toString(),
    )

    /** Markdown and JSON, overwritten each time so the cache never grows. */
    fun write(context: Context, results: List<ExtensionResult>): List<File> {
        val meta = meta()
        val dir = File(context.cacheDir, "ext-health-report").also { it.mkdirs() }
        return listOf(
            File(dir, MD_NAME).also { it.writeText(ExtensionHealthReport.markdown(results, meta)) },
            File(dir, JSON_NAME).also { it.writeText(ExtensionHealthReport.json(results, meta)) },
        )
    }

    fun shareIntent(context: Context, files: List<File>): Intent {
        val uris = ArrayList<Uri>(
            files.map { FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.provider", it) },
        )
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .putExtra(Intent.EXTRA_SUBJECT, context.stringResource(TLMR.strings.ext_health_share_title))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, context.stringResource(TLMR.strings.ext_health_share))
    }

    /** The prefilled new-issue page; the user reads it and presses Submit themselves. */
    fun issueIntent(results: List<ExtensionResult>): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(ExtensionHealthReport.issueUrl(REPO, results, meta())))
}
