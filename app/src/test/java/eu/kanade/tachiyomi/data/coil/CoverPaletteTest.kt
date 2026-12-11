package eu.kanade.tachiyomi.data.coil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CoverPaletteTest {

    private fun swatch(rgb: Int, population: Int, sat: Float, lum: Float) = SwatchInfo(rgb, population, sat, lum)

    @Test
    fun colorfulMidBrightnessDominantWins() {
        val dominant = swatch(1, 500, 0.6f, 0.5f)
        val vibrant = swatch(2, 400, 0.9f, 0.5f)
        assertEquals(1, pickBestSwatch(vibrant, null, dominant, emptyList()))
    }

    @Test
    fun grayDominantFallsBackToVibrantWhenBigEnough() {
        val dominant = swatch(1, 900, 0.05f, 0.5f)
        val vibrant = swatch(2, 300, 0.9f, 0.5f)
        val muted = swatch(3, 350, 0.4f, 0.4f)
        assertEquals(2, pickBestSwatch(vibrant, muted, dominant, emptyList()))
    }

    @Test
    fun tooDarkDominantIsSkipped() {
        val dominant = swatch(1, 900, 0.8f, 0.1f)
        val vibrant = swatch(2, 300, 0.9f, 0.5f)
        assertEquals(2, pickBestSwatch(vibrant, null, dominant, emptyList()))
    }

    @Test
    fun mutedWinsWhenMuchBiggerThanVibrantAndNotBoring() {
        val dominant = swatch(1, 900, 0.05f, 0.5f)
        val vibrant = swatch(2, 100, 0.9f, 0.5f)
        val muted = swatch(3, 500, 0.3f, 0.4f)
        assertEquals(3, pickBestSwatch(vibrant, muted, dominant, emptyList()))
    }

    @Test
    fun lowerSaturationMutedIsAcceptedWhenFarBiggerThanVibrant() {
        val dominant = swatch(1, 900, 0.05f, 0.5f)
        val vibrant = swatch(2, 100, 0.9f, 0.5f)
        // Muted is more than 3x the vibrant population, so the 0.1 limit applies instead of 0.25
        val muted = swatch(3, 500, 0.15f, 0.4f)
        assertEquals(3, pickBestSwatch(vibrant, muted, dominant, emptyList()))
    }

    @Test
    fun fallsBackToTheBiggestVibrantVariantFavoringVibrant() {
        val vibrant = swatch(2, 100, 0.9f, 0.5f)
        val light = swatch(4, 250, 0.9f, 0.7f)
        val dark = swatch(5, 120, 0.9f, 0.3f)
        val muted = swatch(3, 1000, 0.05f, 0.4f)
        // vibrant counts x3 (300) so it beats the light variant (250)
        val result = pickBestSwatch(
            vibrant = vibrant,
            muted = muted,
            dominant = null,
            fallbacks = listOf(vibrant to true, light to false, dark to false),
        )
        assertEquals(2, result)
    }

    @Test
    fun emptyPaletteGivesNoColor() {
        assertNull(pickBestSwatch(null, null, null, emptyList()))
    }

    @Test
    fun ratioIsWidthOverHeight() {
        assertEquals(0.5f, CoverPalette.ratioOf(100, 200))
        assertNull(CoverPalette.ratioOf(-1, -1))
    }
}
