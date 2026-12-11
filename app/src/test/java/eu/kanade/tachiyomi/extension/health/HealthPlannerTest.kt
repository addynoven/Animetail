package eu.kanade.tachiyomi.extension.health

import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HealthPlannerTest {

    private fun target(kind: String, pkg: String, version: String = "1", warning: ContentWarning? = ContentWarning.SAFE) =
        HealthTarget(kind, pkg, pkg.uppercase(), "en", warning, version)

    private fun saved(t: HealthTarget) = ExtensionResult(t.kind, t.pkg, t.name, t.lang, false, t.version, Health.WORKING, null, null, 1, "x")

    private val all = listOf(
        target(HealthKind.MANGA, "m1"),
        target(HealthKind.MANGA, "m2"),
        target(HealthKind.ANIME, "a1"),
        target(HealthKind.MOVIES, "mv1"),
        target(HealthKind.NOVELS, "n1"),
    )

    @Test
    fun `scope by kind`() {
        assertEquals(listOf("m1", "m2"), HealthPlanner.select(all, RunConfig(kinds = HealthKind.kindsOf(HealthKind.MANGA))).map { it.pkg })
        assertEquals(setOf("a1", "mv1"), HealthPlanner.select(all, RunConfig(kinds = HealthKind.kindsOf(HealthKind.ANIME))).map { it.pkg }.toSet())
    }

    @Test
    fun `scope by selected extension`() {
        assertEquals(listOf("n1"), HealthPlanner.select(all, RunConfig(only = setOf("n1"))).map { it.pkg })
    }

    @Test
    fun `an empty selection picks nothing, not everything`() {
        assertEquals(emptyList<HealthTarget>(), HealthPlanner.select(all, RunConfig(only = setOf(""))))
    }

    @Test
    fun `resume skips saved results of the same version`() {
        val chosen = HealthPlanner.select(all, RunConfig())
        val pending = HealthPlanner.pending(chosen, listOf(saved(all[0]), saved(all[2])), retest = false)
        assertEquals(setOf("m2", "mv1", "n1"), pending.map { it.pkg }.toSet())
    }

    @Test
    fun `an updated extension is tested again`() {
        val updated = target(HealthKind.MANGA, "m1", version = "2")
        assertEquals(listOf("m1"), HealthPlanner.pending(listOf(updated), listOf(saved(all[0])), retest = false).map { it.pkg })
    }

    @Test
    fun `retest ignores saved results`() {
        assertEquals(5, HealthPlanner.pending(all, all.map(::saved), retest = true).size)
    }

    @Test
    fun `limit is per kind`() {
        val picked = HealthPlanner.select(all, RunConfig(limit = 1))
        assertEquals(4, picked.size)
        assertEquals(1, picked.count { it.kind == HealthKind.MANGA })
    }

    @Test
    fun `nsfw is skipped when the filter hides it`() {
        val safeOnly = setOf(ContentWarning.SAFE, ContentWarning.MIXED)
        assertNotNull(HealthPlanner.skipReason(ContentWarning.NSFW, safeOnly))
        assertNull(HealthPlanner.skipReason(ContentWarning.SAFE, safeOnly))
        assertNull(HealthPlanner.skipReason(null, safeOnly))
        assertNull(HealthPlanner.skipReason(ContentWarning.NSFW, ContentWarning.entries.toSet()))
        assertNull(HealthPlanner.skipReason(ContentWarning.NSFW, safeOnly, ignoreFilter = true))
    }
}
