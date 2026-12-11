package eu.kanade.tachiyomi.data.coil

import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.SourceFetchResult
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.ui.UiPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata

/** Which entry a cover request is for, as far as cover colors are concerned. */
data class CoverTarget(
    val type: CoverEntryType,
    val entryId: Long,
    val isLibraryEntry: Boolean,
)

/**
 * Called by the cover fetchers with every cover they hand to Coil. Extracts the colors and ratio once per
 * cover (a quarter-size decode) and skips covers that are already known.
 *
 * Idea from Komikku's `MangaCoverFetcher.setRatioAndColorsInScope` (Apache-2.0).
 */
@Inject
@SingleIn(AppScope::class)
class CoverMetadataExtractor(
    private val store: CoverMetadataStore,
    private val uiPreferences: UiPreferences,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Returns [result] unchanged; the extraction runs on the side and never fails the fetch. */
    fun onFetched(target: CoverTarget?, coverKey: String?, result: FetchResult): FetchResult {
        if (target == null || result !is SourceFetchResult) return result
        try {
            if (!uiPreferences.preloadLibraryColor.get()) return result
            if (!store.needsUpdate(target.type, target.entryId, coverKey)) return result
            val image = readImage(result.source) ?: return result
            scope.launch { extract(target, coverKey, image) }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Cover colors skipped" }
        }
        return result
    }

    private fun readImage(source: ImageSource): CoverImage? {
        source.fileOrNull()?.let { return CoverImage.OnDisk(it.toFile()) }
        // A network response that is not cached yet: copy it, the original is read by Coil's decoder.
        return CoverImage.InMemory(source.source().peek().readByteArray())
    }

    private suspend fun extract(target: CoverTarget, coverKey: String?, image: CoverImage) {
        try {
            val result = when (image) {
                is CoverImage.OnDisk -> CoverPalette.fromFile(image.file)
                is CoverImage.InMemory -> CoverPalette.fromBytes(image.bytes)
            } ?: return
            val metadata = CoverMetadata(
                type = target.type,
                entryId = target.entryId,
                coverKey = coverKey,
                dominantColor = result.dominantColor,
                vibrantColor = result.vibrantColor,
                titleTextColor = result.titleTextColor,
                ratio = result.ratio,
            )
            store.save(metadata, persist = target.isLibraryEntry)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to extract cover colors" }
        } catch (e: OutOfMemoryError) {
            logcat(LogPriority.ERROR, e) { "Not enough memory to extract cover colors" }
        }
    }

    private sealed interface CoverImage {
        class OnDisk(val file: java.io.File) : CoverImage
        class InMemory(val bytes: ByteArray) : CoverImage
    }
}
