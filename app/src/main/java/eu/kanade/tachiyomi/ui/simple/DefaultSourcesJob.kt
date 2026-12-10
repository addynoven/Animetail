package eu.kanade.tachiyomi.ui.simple

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.util.system.workManager
import mihon.app.di.appGraph
import java.util.concurrent.TimeUnit

/**
 * Keeps the managed default sources current: refreshes the config, updates only the sources the app installed
 * itself (never ones the user installed), and replaces dead ones with the next fallback.
 */
class DefaultSourcesJob(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            applicationContext.appGraph.defaultSourcesManager.updateManaged()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "DefaultSourcesUpdate"

        fun setupTask(context: Context) {
            val request = PeriodicWorkRequestBuilder<DefaultSourcesJob>(12, TimeUnit.HOURS)
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .addTag(TAG)
                .build()
            context.workManager.enqueueUniquePeriodicWork(TAG, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
