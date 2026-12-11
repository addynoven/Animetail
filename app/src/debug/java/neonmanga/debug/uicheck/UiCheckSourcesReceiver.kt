package neonmanga.debug.uicheck

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mihon.app.di.AppGraph
import mihon.core.metro.GraphProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Debug-only. `adb shell am broadcast -n <pkg>/neonmanga.debug.uicheck.UiCheckSourcesReceiver`
 * writes `<externalFilesDir>/ext-ui/sources.json`: every installed extension with its source ids,
 * so scripts/ext-ui-check.py can open a Browse screen by id (MainActivity action neonmanga.debug.OPEN_BROWSE).
 */
class UiCheckSourcesReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                write(context)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun write(context: Context) {
        @Suppress("UNCHECKED_CAST")
        val graph = (context.applicationContext as GraphProvider<AppGraph>).graph
        val out = JSONArray()
        graph.mangaExtensionManager.getLoadedExtensions().forEach { ext ->
            out.put(entry("manga", ext.pkgName, ext.name, ext.sources.filterIsInstance<CatalogueSource>().map { Triple(it.id, it.name, it.lang) }))
        }
        graph.animeExtensionManager.getLoadedExtensions().forEach { ext ->
            out.put(entry("anime", ext.pkgName, ext.name, ext.sources.filterIsInstance<AnimeCatalogueSource>().map { Triple(it.id, it.name, it.lang) }))
        }
        val dir = File(context.getExternalFilesDir(null), "ext-ui").apply { mkdirs() }
        File(dir, "sources.json").writeText(out.toString())
    }

    private fun entry(kind: String, pkg: String, name: String, sources: List<Triple<Long, String, String>>) = JSONObject()
        .put("kind", kind).put("pkg", pkg).put("name", name)
        .put("sources", JSONArray(sources.map { JSONObject().put("id", it.first.toString()).put("name", it.second).put("lang", it.third) }))
}
