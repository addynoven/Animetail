package eu.kanade.tachiyomi.extension.health

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HealthClassifierTest {

    private fun ok(stage: String, ms: Long = 100) = StageResult(stage, true, ms)
    private fun fail(stage: String, error: String, ms: Long = 100) = StageResult(stage, false, ms, error)

    @Test
    fun `all stages passing is working`() {
        assertEquals(Health.WORKING, HealthClassifier.classifySource(listOf(ok("popular"), ok("details"))))
    }

    @Test
    fun `a stage over twenty seconds is slow`() {
        assertEquals(Health.SLOW, HealthClassifier.classifySource(listOf(ok("popular", 20_001), ok("details"))))
        assertEquals(Health.WORKING, HealthClassifier.classifySource(listOf(ok("popular", 20_000))))
    }

    @Test
    fun `a failed stage is broken`() {
        assertEquals(Health.BROKEN, HealthClassifier.classifySource(listOf(ok("popular"), fail("chapters", "HTTP error 404"))))
    }

    @Test
    fun `a cloudflare error is cloudflare, not broken`() {
        assertEquals(Health.CLOUDFLARE, HealthClassifier.classifySource(listOf(fail("popular", "Blocked by Cloudflare (challenge)"))))
        assertEquals(Health.CLOUDFLARE, HealthClassifier.classifySource(listOf(fail("popular", "Just a moment..."))))
    }

    @Test
    fun `a later timeout is slow, a first-call timeout is broken`() {
        assertEquals(Health.SLOW, HealthClassifier.classifySource(listOf(ok("popular"), fail("details", "timeout after 20s"))))
        assertEquals(Health.BROKEN, HealthClassifier.classifySource(listOf(fail("popular", "timeout after 15s"))))
    }

    @Test
    fun `a failure beats slowness`() {
        assertEquals(Health.BROKEN, HealthClassifier.classifySource(listOf(ok("popular", 30_000), fail("details", "boom"))))
    }

    @Test
    fun `load failure makes the extension not loadable`() {
        assertEquals(Health.NOT_LOADABLE, HealthClassifier.classifyExtension("Untrusted", listOf(Health.WORKING)))
        assertEquals(Health.NOT_LOADABLE, HealthClassifier.classifyExtension("Filtered", emptyList()))
    }

    @Test
    fun `one working source is enough for the extension`() {
        assertEquals(Health.WORKING, HealthClassifier.classifyExtension(null, listOf(Health.BROKEN, Health.WORKING)))
        assertEquals(Health.SLOW, HealthClassifier.classifyExtension(null, listOf(Health.BROKEN, Health.SLOW)))
        assertEquals(Health.CLOUDFLARE, HealthClassifier.classifyExtension(null, listOf(Health.BROKEN, Health.CLOUDFLARE)))
        assertEquals(Health.BROKEN, HealthClassifier.classifyExtension(null, listOf(Health.BROKEN, Health.BROKEN)))
    }

    @Test
    fun `an extension with no sources is broken`() {
        assertEquals(Health.BROKEN, HealthClassifier.classifyExtension(null, emptyList()))
    }

    @Test
    fun `movie extensions are told from anime by name`() {
        assertTrue(HealthClassifier.isMovieExtension("eu.kanade.tachiyomi.animeextension.all.streamingcommunity", "StreamingCommunity"))
        assertTrue(HealthClassifier.isMovieExtension("eu.kanade.tachiyomi.animeextension.en.movies2watch", "Movies2Watch"))
        assertFalse(HealthClassifier.isMovieExtension("eu.kanade.tachiyomi.animeextension.en.gogoanime", "GogoAnime"))
    }

    @Test
    fun `skipped and not loadable group as the results screen shows them`() {
        assertEquals(HealthClassifier.Group.SKIPPED, HealthClassifier.groupOf(Health.SKIPPED))
        assertEquals(HealthClassifier.Group.BROKEN, HealthClassifier.groupOf(Health.NOT_LOADABLE))
        assertEquals(HealthClassifier.Group.SLOW, HealthClassifier.groupOf(Health.SLOW))
    }
}
