package eu.kanade.tachiyomi.extension.health

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

/** Where a run stands, for the screen and the notification. */
data class RunProgress(
    val running: Boolean = false,
    /** probe, full, waiting-wifi, finishing, done. */
    val phase: String = "idle",
    val finished: Int = 0,
    val total: Int = 0,
    val current: String? = null,
    /** True once a run was cancelled or stopped early, so the screen offers Resume. */
    val interrupted: Boolean = false,
)

/**
 * Results of the health test, kept in memory (a few hundred bytes each) and in `ext-health/results.json` in the app's
 * own files folder. Only the verdicts are stored, nothing about the user, so the file is safe to share.
 * The folder is the one `scripts/ext-health.sh` pulls from.
 */
class ExtensionHealthStore private constructor(context: Context) {
    private val json = Json { prettyPrint = false; encodeDefaults = true; ignoreUnknownKeys = true }
    private val dir = (context.getExternalFilesDir(null) ?: context.filesDir).let { File(it, "ext-health") }.also { it.mkdirs() }
    private val resultsFile = File(dir, "results.json")
    private val statusFile = File(dir, "status.json")
    private val lock = Any()
    private var lastSave = 0L

    private val _results = MutableStateFlow(load())
    val results: StateFlow<List<ExtensionResult>> = _results.asStateFlow()

    private val _progress = MutableStateFlow(RunProgress())
    val progress: StateFlow<RunProgress> = _progress.asStateFlow()

    val folder: File get() = dir

    private fun load(): List<ExtensionResult> = runCatching {
        json.decodeFromString(ListSerializer(ExtensionResult.serializer()), resultsFile.readText())
    }.getOrDefault(emptyList())

    fun put(result: ExtensionResult) {
        _results.update { list -> list.filterNot { it.kind == result.kind && it.pkg == result.pkg } + result }
        save(force = false)
    }

    /** Forgets the saved results of these packages (all when [pkgs] is null). */
    fun clear(pkgs: Set<String>? = null) {
        _results.update { list -> if (pkgs == null) emptyList() else list.filterNot { it.pkg in pkgs } }
        save(force = true)
    }

    fun updateProgress(block: (RunProgress) -> RunProgress) {
        _progress.update(block)
        writeStatus()
    }

    /** Writes results.json now. */
    fun flush() = save(force = true)

    /** At most every 5 s unless [force]: with 1700 extensions the file is a few MB. */
    private fun save(force: Boolean) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (!force && now - lastSave < SAVE_INTERVAL_MS) return
            lastSave = now
            val tmp = File(dir, "results.json.tmp")
            tmp.writeText(json.encodeToString(ListSerializer(ExtensionResult.serializer()), _results.value))
            tmp.renameTo(resultsFile)
        }
    }

    /** status.json is what scripts/ext-health.sh polls. */
    private fun writeStatus() {
        val p = _progress.value
        val state = if (p.running) "running" else "done"
        runCatching {
            statusFile.writeText(
                """{"state":"$state","phase":"${p.phase}","finished":${p.finished},"total":${p.total},""" +
                    """"current":${p.current?.let { "\"${it.replace("\"", "'")}\"" } ?: "null"},"updated":"${Instant.now()}"}""",
            )
        }
    }

    companion object {
        private const val SAVE_INTERVAL_MS = 5_000L

        @Volatile private var instance: ExtensionHealthStore? = null

        fun get(context: Context): ExtensionHealthStore = instance ?: synchronized(this) {
            instance ?: ExtensionHealthStore(context.applicationContext).also { instance = it }
        }
    }
}
