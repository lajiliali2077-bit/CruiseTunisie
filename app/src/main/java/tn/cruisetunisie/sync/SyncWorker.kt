package tn.cruisetunisie.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import tn.cruisetunisie.CruiseApp

/**
 * Background worker that pushes the offline queue (PendingOpEntity) to Firestore.
 * Phase 1: skeleton only. Without Firebase the app stays in local mode and the queue is kept.
 */
class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as CruiseApp).container
        if (!container.firebase.isConfigured) return Result.success()

        val pending = container.db.pendingOpDao().getAll(BATCH_SIZE)
        if (pending.isEmpty()) return Result.success()

        // TODO Phase 9: push ops via FirestoreDataSource (last-write-wins on updatedAt),
        //  delete each op on success, increment attempts and return Result.retry() on network failure.
        return Result.success()
    }

    private companion object {
        const val BATCH_SIZE = 50
    }
}
