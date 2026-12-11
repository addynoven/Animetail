package neonmanga.debug.exthealth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug-only adb trigger for the extension health test (the test itself lives in
 * `eu.kanade.tachiyomi.extension.health` and ships in every build). Start with
 * `adb shell am broadcast -n <pkg>/neonmanga.debug.exthealth.ExtensionHealthReceiver --es kinds manga,anime --ei limit 5`
 * Extras: kinds (manga,anime,movies,novels; default all), limit (per kind, 0 = all), reset (true = ignore saved results),
 * only (comma separated package names), mode (install | test | all; default all), stop (true = stop a running test),
 * concurrency (default 8).
 */
class ExtensionHealthReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = Intent(context, DebugExtensionHealthService::class.java).putExtras(intent)
        context.startForegroundService(service)
    }
}
