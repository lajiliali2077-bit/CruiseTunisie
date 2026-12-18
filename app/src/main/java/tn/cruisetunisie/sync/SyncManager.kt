package tn.cruisetunisie.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.AppDatabase
import java.util.concurrent.TimeUnit

/**
 * Schedules synchronisation of the offline queue (pending ops in Room) with Firestore,
 * through WorkManager, only when a network is available.
 */
class SyncManager(context: Context, private val db: AppDatabase) {

    private val workManager = WorkManager.getInstance(context.applicationContext)

    private val networkConstraint = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** Number of local changes not yet pushed to the server (shown in the UI). */
    val pendingCount: Flow<Int> = db.pendingOpDao().observeCount()

    /** Asks for a sync as soon as the network allows it (idempotent: KEEP). */
    fun requestSync() {
        workManager.enqueueUniqueWork(WORK_SYNC_NOW, ExistingWorkPolicy.KEEP, oneTimeRequest())
    }

    /**
     * « Synchroniser maintenant »: REPLACE, so a sync waiting in its backoff delay starts again right away
     * (an interrupted push is harmless: ops are only removed after the server acknowledged them).
     */
    fun syncNow() {
        workManager.enqueueUniqueWork(WORK_SYNC_NOW, ExistingWorkPolicy.REPLACE, oneTimeRequest())
    }

    /** Periodic safety net (every 15 minutes, the WorkManager minimum). */
    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_SYNC_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun oneTimeRequest(): OneTimeWorkRequest = OneTimeWorkRequestBuilder<SyncWorker>()
        .setConstraints(networkConstraint)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
        .build()

    companion object {
        const val WORK_SYNC_NOW = "sync_now"
        const val WORK_SYNC_PERIODIC = "sync_periodic"

        /** Initial backoff, same base as SyncLogic.backoffMs (30 s, then doubled at each retry). */
        const val BACKOFF_SECONDS = 30L
        private const val PERIOD_MINUTES = 15L
    }
}
