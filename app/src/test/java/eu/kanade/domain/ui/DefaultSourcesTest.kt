package eu.kanade.domain.ui

import eu.kanade.domain.ui.defaults.DefaultSourcesConfig
import eu.kanade.domain.ui.defaults.DefaultSourcesPlanner
import eu.kanade.domain.ui.defaults.ManagedEntry
import eu.kanade.domain.ui.defaults.SourceHealth
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class DefaultSourcesTest {

    private fun m(id: String) = ManagedEntry(id, id, "manga", "eu.kanade.tachiyomi.extension.all.$id")

    @Test
    fun `shipped asset parses and keeps the owner order`() {
        val text = File("src/main/assets/default-sources.json").readText()
        val c = DefaultSourcesConfig.parse(text, 1)!!
        assertEquals(listOf("mangafire", "mangakakalot", "mangadex"), c.entries("manga").map { it.id })
        assertEquals(listOf("anikoto", "reanime", "gogoanime"), c.entries("anime").map { it.id })
        assertTrue(c.entries("movies").isNotEmpty())
        assertEquals("royalroad", c.entries("novels").first().id)
    }

    @Test
    fun `remote copy in the repo matches the built-in one`() {
        assertEquals(
            File("src/main/assets/default-sources.json").readText(),
            File("../config/default-sources.json").readText(),
        )
    }

    @Test
    fun `bad json, other schema and too-new config are rejected`() {
        assertNull(DefaultSourcesConfig.parse("nope", 1))
        assertNull(DefaultSourcesConfig.parse("""{"schema":2}""", 1))
        assertNull(DefaultSourcesConfig.parse("""{"schema":1,"minAppVersionCode":50}""", 10))
        assertNotNull(DefaultSourcesConfig.parse("""{"schema":1,"minAppVersionCode":10}""", 10))
    }

    @Test
    fun `invalid entries are dropped, not the whole config`() {
        val text = """{"content":{"manga":{"entries":[
            {"id":"ok","kind":"manga","pkg":"eu.kanade.tachiyomi.extension.all.ok"},
            {"id":"evil","kind":"manga","pkg":"com.evil.app"},
            {"id":"ok","kind":"manga","pkg":"eu.kanade.tachiyomi.extension.all.dup"},
            {"id":"wrongkind","kind":"anime","pkg":"eu.kanade.tachiyomi.extension.all.x"}
        ]}}}"""
        val c = DefaultSourcesConfig.parse(text, 1)!!
        assertEquals(listOf("ok"), c.entries("manga").map { it.id })
    }

    @Test
    fun `anime flag off removes anime and movies, blocked ids are skipped`() {
        val text = """{"blocked":["b"],"content":{
          "anime":{"enabled":false,"entries":[{"id":"a","kind":"anime","pkg":"eu.kanade.tachiyomi.animeextension.en.a"}]},
          "movies":{"entries":[{"id":"mv","kind":"anime","pkg":"eu.kanade.tachiyomi.animeextension.en.mv"}]},
          "manga":{"entries":[{"id":"b","kind":"manga","pkg":"eu.kanade.tachiyomi.extension.all.b"},
                              {"id":"c","kind":"manga","pkg":"eu.kanade.tachiyomi.extension.all.c"}]}}}"""
        val c = DefaultSourcesConfig.parse(text, 1)!!
        assertTrue(c.entries("anime").isEmpty())
        assertTrue(c.entries("movies").isEmpty())
        assertEquals(listOf("c"), c.entries("manga").map { it.id })
    }

    @Test
    fun `a newer revision wins even when it is the built-in copy`() {
        val oldCached = DefaultSourcesConfig(revision = 1, ttlHours = 2)
        val newBuiltIn = DefaultSourcesConfig(revision = 2, ttlHours = 1)
        assertEquals(newBuiltIn, DefaultSourcesConfig.choose(newBuiltIn, oldCached, null))
        assertEquals(oldCached, DefaultSourcesConfig.choose(DefaultSourcesConfig(revision = 0), oldCached, null))
    }

    @Test
    fun `remote beats cached beats built-in`() {
        val a = DefaultSourcesConfig(ttlHours = 1)
        val b = DefaultSourcesConfig(ttlHours = 2)
        val c = DefaultSourcesConfig(ttlHours = 3)
        assertEquals(c, DefaultSourcesConfig.choose(a, b, c))
        assertEquals(b, DefaultSourcesConfig.choose(a, b, null))
        assertEquals(a, DefaultSourcesConfig.choose(a, null, null))
    }

    @Test
    fun `planner takes the first usable entries and skips dead ones`() {
        val e = listOf(m("a"), m("b"), m("c"))
        val p = DefaultSourcesPlanner.plan(e, 2, dead = setOf("a"), isInstalled = { it.id == "c" })
        assertEquals(listOf("c"), p.active.map { it.id })
        assertEquals(listOf("b"), p.toInstall.map { it.id })
        assertFalse(p.exhausted)
    }

    @Test
    fun `planner reports exhausted when all are dead`() {
        val e = listOf(m("a"), m("b"))
        val p = DefaultSourcesPlanner.plan(e, 1, dead = setOf("a", "b"), isInstalled = { false })
        assertTrue(p.exhausted)
        assertTrue(p.toInstall.isEmpty())
    }

    @Test
    fun `health marks dead after consecutive failures and a success clears it`() {
        val h = SourceHealth(threshold = 3)
        h.failure("a"); h.failure("a")
        assertFalse(h.isDead("a"))
        h.failure("a")
        assertTrue(h.isDead("a"))
        h.success("a")
        assertFalse(h.isDead("a"))
        h.failure("b"); h.failure("b"); h.failure("b")
        assertEquals(setOf("b"), SourceHealth(3, h.snapshot()).dead())
        h.reset()
        assertTrue(h.dead().isEmpty())
    }
}
