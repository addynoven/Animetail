package neonmanga.debug.exthealth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug-only entry point. Start with
 * `adb shell am broadcast -n <pkg>/neonmanga.debug.exthealth.ExtensionHealthReceiver --es kinds manga,anime --ei limit 5`
 * Extras: kinds (manga,anime,movies,novels; default all), limit (per kind, 0 = all), reset (true = ignore saved results),
 * only (comma separated package names), mode (install | test | all; default all), stop (true = stop a running test).
 */
class ExtensionHealthReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = Intent(context, ExtensionHealthService::class.java).putExtras(intent)
        context.startForegroundService(service)
    }
}
