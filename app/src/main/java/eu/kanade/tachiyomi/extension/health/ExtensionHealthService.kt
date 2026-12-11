package eu.kanade.tachiyomi.extension.health

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.tail.TLMR

/**
 * Runs [ExtensionHealthRunner] as a foreground service so the test keeps going with the screen off or the app in the
 * background. Shows a progress notification with a Cancel action. Results are saved as they come, so starting it again
 * resumes where a cancelled or interrupted run stopped.
 */
class ExtensionHealthService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(NOTIFICATION_ID, progressNotification(RunProgress(running = true, phase = "preparing")), foregroundType())

        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY

        val store = ExtensionHealthStore.get(this)
        val graph = appGraph
        val prefs = graph.extensionHealthPreferences
        val config = RunConfig(
            kinds = intent?.getStringArrayExtra(EXTRA_KINDS)?.toSet() ?: HealthKind.ALL,
            only = intent?.getStringArrayExtra(EXTRA_ONLY)?.toSet().orEmpty(),
            retest = intent?.getBooleanExtra(EXTRA_RETEST, false) ?: false,
            concurrency = prefs.concurrency.get().takeIf { it > 0 }?.coerceAtMost(ExtensionHealthRunner.MAX_CONCURRENCY)
                ?: ExtensionHealthRunner.defaultConcurrency(this),
            wifiOnly = prefs.wifiOnly.get(),
        )

        acquireWakeLock()
        store.progress.onEach { notify(progressNotification(it)) }.launchIn(scope)
        job = scope.launch {
            var cancelled = false
            try {
                ExtensionHealthRunner(applicationContext, graph, store, config).run()
            } catch (e: CancellationException) {
                cancelled = true
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "ExtHealth: run crashed" }
                store.updateProgress { it.copy(running = false, phase = "cancelled", interrupted = true) }
            } finally {
                releaseWakeLock()
                store.flush()
                finish(store, cancelled)
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 limits a data-sync service to about six hours and then calls this; stop cleanly so the run can resume. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private fun finish(store: ExtensionHealthStore, cancelled: Boolean) {
        scope.coroutineContext[Job]?.children?.forEach { if (it !== job) it.cancel() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        val counts = ExtensionHealthReport.counts(store.results.value)
        val text = if (cancelled) {
            stringResource(TLMR.strings.ext_health_notification_stopped)
        } else {
            "${stringResource(TLMR.strings.ext_health_group_working)} ${counts[HealthClassifier.Group.WORKING]} · " +
                "${stringResource(TLMR.strings.ext_health_group_broken)} ${counts[HealthClassifier.Group.BROKEN]}"
        }
        notify(
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle(stringResource(if (cancelled) TLMR.strings.ext_health_notification_stopped else TLMR.strings.ext_health_notification_done))
                .setContentText(text)
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build(),
            DONE_NOTIFICATION_ID,
        )
        stopSelf()
    }

    private fun progressNotification(p: RunProgress) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle(stringResource(TLMR.strings.ext_health_notification_title))
        .setContentText(
            if (p.phase == "waiting-wifi") {
                stringResource(TLMR.strings.ext_health_notification_waiting_wifi)
            } else {
                stringResource(TLMR.strings.ext_health_notification_progress, p.finished, p.total)
            },
        )
        .setProgress(p.total.coerceAtLeast(1), p.finished, p.total == 0)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openAppIntent())
        .addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            stringResource(TLMR.strings.ext_health_cancel),
            PendingIntent.getService(
                this,
                0,
                Intent(this, ExtensionHealthService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private fun openAppIntent() = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(notification: android.app.Notification, id: Int = NOTIFICATION_ID) {
        runCatching { getSystemService(NotificationManager::class.java).notify(id, notification) }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, stringResource(TLMR.strings.ext_health_channel), NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun foregroundType() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "neonmanga:ext-health").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    companion object {
        private const val CHANNEL = "ext_health"
        private const val NOTIFICATION_ID = 0x4ea1
        private const val DONE_NOTIFICATION_ID = 0x4ea2
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60 * 60 * 1000
        const val ACTION_CANCEL = "eu.kanade.tachiyomi.extension.health.CANCEL"
        const val EXTRA_KINDS = "kinds"
        const val EXTRA_ONLY = "only"
        const val EXTRA_RETEST = "retest"

        /** Starts a run from the screen. [kinds] are [HealthKind] values, [only] package names (empty: no filter). */
        fun start(context: Context, kinds: Set<String>, only: Set<String> = emptySet(), retest: Boolean = false) {
            val intent = Intent(context, ExtensionHealthService::class.java)
                .putExtra(EXTRA_KINDS, kinds.toTypedArray())
                .putExtra(EXTRA_ONLY, only.toTypedArray())
                .putExtra(EXTRA_RETEST, retest)
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, ExtensionHealthService::class.java).setAction(ACTION_CANCEL))
        }
    }
}
