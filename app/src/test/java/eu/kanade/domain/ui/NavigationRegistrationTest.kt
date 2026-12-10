package eu.kanade.domain.ui

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Opening a screen that has no `entry<...>` in AppNavGraph crashes the app ("Unknown screen"). This reads the
 * sources and checks that every settings screen offered in the settings lists, and every NavKey route, is registered.
 */
class NavigationRegistrationTest {
    private val graph = File("src/main/java/mihon/core/navigation/AppNavGraph.kt").readText()
    private val registered = Regex("""entry<([\w.]+)>""").findAll(graph).map { it.groupValues[1].substringAfterLast('.') }.toSet()

    @Test
    fun `every settings screen listed in settings is registered`() {
        val dir = File("src/main/java/eu/kanade/presentation/more/settings/screen")
        val listed = listOf("SettingsMainScreen.kt", "SettingsSearchScreen.kt")
            .flatMap { f -> Regex("""\bSettings\w+Screen\b""").findAll(File(dir, f).readText()).map { it.value }.toList() }
            .toSet()
        val screens = dir.listFiles().orEmpty()
            .filter { it.name.startsWith("Settings") && it.readText().contains("object ${it.nameWithoutExtension} :") }
            .map { it.nameWithoutExtension }
            .toSet()
        val missing = (listed intersect screens) - registered
        assertTrue(missing.isEmpty(), "Settings screens without an entry in AppNavGraph: $missing")
    }

    @Test
    fun `every route key is registered`() {
        val routes = File("../core/navigation/src/main/kotlin/mihon/core/navigation/AppRoutes.kt").readText()
        val keys = routes.split("@Serializable").filter { it.contains(": NavKey") }
            .mapNotNull { Regex("""(?:class|object)\s+(\w+)""").find(it)?.groupValues?.get(1) }.toSet()
        assertTrue(keys.isNotEmpty())
        val missing = keys - registered
        assertTrue(missing.all { it in TOP_LEVEL }, "Routes without an entry in AppNavGraph: ${missing - TOP_LEVEL}")
    }

    private companion object {
        val TOP_LEVEL = emptySet<String>()
    }
}
