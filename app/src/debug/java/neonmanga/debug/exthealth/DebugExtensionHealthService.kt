package neonmanga.debug.exthealth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import eu.kanade.tachiyomi.extension.health.ExtensionHealthRunner
import eu.kanade.tachiyomi.extension.health.ExtensionHealthStore
import eu.kanade.tachiyomi.extension.health.HealthKind
import eu.kanade.tachiyomi.extension.health.RunConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.app.di.appGraph
import mihon.domain.extension.model.ContentWarning
import tachiyomi.core.common.util.system.logcat

/**
 * Debug harness for scripts/ext-health.sh: optionally installs every listed extension ([DebugExtensionInstaller]), then
 * runs the same [ExtensionHealthRunner] the app uses, with NSFW extensions included.
 */
class DebugExtensionHealthService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Extension health (debug)", NotificationManager.IMPORTANCE_LOW))
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Extension health harness running")
            .setOngoing(true)
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        if (intent?.getBooleanExtra("stop", false) == true) {
            job?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) {
            logcat(LogPriority.WARN) { "ExtHealth: a run is already active" }
            return START_NOT_STICKY
        }
        val kinds = intent?.getStringExtra("kinds")?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }
            ?.toSet() ?: HealthKind.ALL
        val limit = intent?.getIntExtra("limit", 0) ?: 0
        val reset = intent?.getBooleanExtra("reset", false) ?: false
        val only = intent?.getStringExtra("only")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        val concurrency = intent?.getIntExtra("concurrency", 8) ?: 8
        val mode = intent?.getStringExtra("mode") ?: "all"

        val graph = appGraph
        val store = ExtensionHealthStore.get(this)
        job = scope.launch {
            try {
                // Load every extension whatever its content warning, including the NSFW ones
                graph.sourcePreferences.enabledContentWarnings.set(ContentWarning.entries.toSet())
                graph.sourcePreferences.applyContentWarningsToInstalled.set(false)
                val installer = DebugExtensionInstaller(applicationContext, graph, store.folder, kinds, only, limit)
                if (reset) {
                    store.clear()
                    installer.reset()
                }
                if (mode == "install" || mode == "all") installer.run()
                if (mode == "test" || mode == "all") {
                    val config = RunConfig(
                        kinds = kinds,
                        only = only,
                        concurrency = concurrency,
                        wifiOnly = false,
                        limit = limit,
                        targets = installer.recordedTargets(),
                        ignoreContentWarnings = true,
                    )
                    ExtensionHealthRunner(applicationContext, graph, store, config).run()
                } else {
                    store.updateProgress { it.copy(running = false, phase = "done", current = null) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "ExtHealth: run crashed" }
                store.updateProgress { it.copy(running = false, phase = "done") }
            } finally {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "ext_health_debug"
    }
}
