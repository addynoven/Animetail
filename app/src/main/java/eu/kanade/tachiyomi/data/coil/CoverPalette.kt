package eu.kanade.tachiyomi.data.coil

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.palette.graphics.Palette
import java.io.File

/**
 * Cover color extraction. [getBestColor] is a port of Komikku's `Palette.getBestColor()`
 * (Apache-2.0, original author Jays2Kings).
 */
object CoverPalette {

    /** Covers are decoded at a quarter of their size, which is plenty for picking colors. */
    const val SUB_SAMPLE = 4

    data class Result(
        val dominantColor: Int?,
        val vibrantColor: Int?,
        val titleTextColor: Int?,
        val ratio: Float?,
    )

    fun fromFile(file: File): Result? {
        val options = BitmapFactory.Options().apply { inSampleSize = SUB_SAMPLE }
        val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
        return fromBitmap(bitmap, options.outWidth, options.outHeight)
    }

    fun fromBytes(bytes: ByteArray): Result? {
        val options = BitmapFactory.Options().apply { inSampleSize = SUB_SAMPLE }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return fromBitmap(bitmap, options.outWidth, options.outHeight)
    }

    /** For a bitmap that was already decoded elsewhere (its size says nothing about the cover ratio). */
    fun fromDecodedBitmap(bitmap: Bitmap, recycle: Boolean = true): Result {
        return fromBitmap(bitmap, -1, -1, recycle)
    }

    private fun fromBitmap(bitmap: Bitmap, width: Int, height: Int, recycle: Boolean = true): Result {
        try {
            val palette = Palette.from(bitmap).generate()
            val dominant = palette.dominantSwatch
            return Result(
                dominantColor = dominant?.rgb,
                vibrantColor = palette.getBestColor(),
                titleTextColor = dominant?.titleTextColor,
                ratio = ratioOf(width, height),
            )
        } finally {
            if (recycle) bitmap.recycle()
        }
    }

    fun ratioOf(width: Int, height: Int): Float? {
        return if (width > 0 && height > 0) width / height.toFloat() else null
    }
}

/** Picks the most pleasant seed color of a [Palette]: dominant when colorful, else vibrant, else muted. */
fun Palette.getBestColor(): Int? {
    return pickBestSwatch(
        vibrant = vibrantSwatch?.let { SwatchInfo(it.rgb, it.population, it.hsl[1], it.hsl[2]) },
        muted = mutedSwatch?.let { SwatchInfo(it.rgb, it.population, it.hsl[1], it.hsl[2]) },
        dominant = dominantSwatch?.let { SwatchInfo(it.rgb, it.population, it.hsl[1], it.hsl[2]) },
        fallbacks = listOfNotNull(vibrantSwatch, lightVibrantSwatch, darkVibrantSwatch)
            .map { SwatchInfo(it.rgb, it.population, it.hsl[1], it.hsl[2]) to (it === vibrantSwatch) },
    )
}

internal data class SwatchInfo(val rgb: Int, val population: Int, val saturation: Float, val luminance: Float)

/** The selection rules of Komikku's `getBestColor`, separated from [Palette] so they can be unit tested. */
internal fun pickBestSwatch(
    vibrant: SwatchInfo?,
    muted: SwatchInfo?,
    dominant: SwatchInfo?,
    fallbacks: List<Pair<SwatchInfo, Boolean>>,
): Int? {
    // How big is the vibrant color
    val vibPopulation = vibrant?.population ?: -1
    // Saturation of the most dominant color
    val domSat = dominant?.saturation ?: 0f
    // Brightness of the most dominant color
    val domLum = dominant?.luminance ?: -1f
    // How big is the muted color
    val mutedPopulation = muted?.population ?: -1
    // Saturation of the muted color
    val mutedSat = muted?.saturation ?: 0f
    // If muted color is 3 times bigger than vibrant color then minimum acceptable saturation
    // for muted color is lower (more likely to use it even if it's not colorful)
    val mutedSatMinAcceptable = if (mutedPopulation > vibPopulation * 3f) 0.1f else 0.25f

    val dominantIsColorful = domSat >= .25f
    val dominantBrightnessJustRight = domLum <= .8f && domLum > .2f
    val vibrantIsConsiderableBigEnough = vibPopulation >= mutedPopulation * 0.75f
    val mutedIsBig = mutedPopulation > vibPopulation * 1.5f
    val mutedIsNotTooBoring = mutedSat > mutedSatMinAcceptable

    return when {
        dominantIsColorful && dominantBrightnessJustRight -> dominant
        // use vibrant color even if it's only 0.75 times smaller than muted color
        vibrantIsConsiderableBigEnough -> vibrant
        // use muted color if it's 1.5 times bigger than vibrant color and colorful enough (above the limit)
        mutedIsBig && mutedIsNotTooBoring -> muted
        // return major vibrant color variant with more favor of vibrant color (size x3)
        else -> fallbacks.maxByOrNull { (swatch, isVibrant) ->
            if (isVibrant) vibPopulation * 3 else swatch.population
        }?.first
    }?.rgb
}
