package neonmanga.debug.exthealth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.metro.GraphProvider
import mihon.app.di.AppGraph
import tachiyomi.core.common.util.system.logcat

/** Runs [ExtensionHealthRunner] as a foreground service so the process survives while the app is in the background. */
class ExtensionHealthService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Extension health", NotificationManager.IMPORTANCE_LOW))
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Extension health test running")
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
        val config = RunConfig(
            kinds = intent?.getStringExtra("kinds")?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }
                ?.toSet() ?: RunConfig.ALL_KINDS,
            limit = intent?.getIntExtra("limit", 0) ?: 0,
            reset = intent?.getBooleanExtra("reset", false) ?: false,
            only = intent?.getStringExtra("only")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty(),
            concurrency = intent?.getIntExtra("concurrency", 8) ?: 8,
            mode = intent?.getStringExtra("mode") ?: "all",
        )
        @Suppress("UNCHECKED_CAST")
        val graph = (applicationContext as GraphProvider<AppGraph>).graph
        job = scope.launch {
            try {
                ExtensionHealthRunner(applicationContext, graph, config).run()
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "ExtHealth: run crashed" }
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
        const val CHANNEL = "ext_health"
    }
}
