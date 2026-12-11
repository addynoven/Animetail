package eu.kanade.tachiyomi.data.coil

import android.content.Context
import android.graphics.Bitmap
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.cover.model.CoverEntryType
import tachiyomi.domain.cover.model.CoverMetadata

/**
 * Fallback for an entry whose colors are not cached yet, for instance when preloading is off. The cover goes
 * through the normal image loader (so it is not downloaded twice) at a small size, then lands in the cache.
 */
object CoverSeedLoader {

    private const val DECODE_SIZE = 150

    suspend fun ensureColors(
        context: Context,
        store: CoverMetadataStore,
        type: CoverEntryType,
        entryId: Long,
        coverData: Any,
    ) {
        if (store.get(type, entryId)?.vibrantColor != null) return
        try {
            val request = ImageRequest.Builder(context)
                .data(coverData)
                .size(Size(DECODE_SIZE, DECODE_SIZE))
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(request) as? SuccessResult ?: return
            val colors = withContext(Dispatchers.Default) {
                val bitmap = result.image.toBitmap().let {
                    if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it
                }
                CoverPalette.fromDecodedBitmap(bitmap, recycle = false)
            }
            val known = store.get(type, entryId)
            store.save(
                CoverMetadata(
                    type = type,
                    entryId = entryId,
                    coverKey = known?.coverKey,
                    dominantColor = known?.dominantColor ?: colors.dominantColor,
                    vibrantColor = colors.vibrantColor,
                    titleTextColor = known?.titleTextColor ?: colors.titleTextColor,
                    ratio = known?.ratio,
                ),
                // Already-persisted rows are refreshed by the fetcher; this only fills the in-memory seed.
                persist = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Failed to read the cover seed color" }
        }
    }
}
