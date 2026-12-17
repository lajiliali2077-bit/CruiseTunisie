package tn.cruisetunisie.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.withTimeoutOrNull
import tn.cruisetunisie.CruiseApp
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PendingOpEntity
import tn.cruisetunisie.data.remote.JsonMaps
import kotlin.coroutines.cancellation.CancellationException

/**
 * Background worker that pushes the offline queue (PendingOpEntity) to Firestore, oldest first.
 * CREATE/UPDATE = set(merge) of the payload, DELETE = delete. A successful op is removed; a failed op
 * gets attempts + 1 and the worker asks for a retry (exponential backoff); ops failing 5 times are dropped.
 * Without Firebase the app stays in local mode and the queue is kept.
 */
class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as CruiseApp).container
        if (!container.firebase.isConfigured) return Result.success()

        val dao = container.db.pendingOpDao()
        val failedIds = mutableSetOf<Long>()
        while (true) {
            val batch = dao.getAll(BATCH_SIZE).filter { it.id !in failedIds }
            if (batch.isEmpty()) break
            for (op in batch) {
                if (op.attempts >= MAX_ATTEMPTS) {
                    dao.delete(op.id)
                    continue
                }
                if (push(container, op)) {
                    dao.delete(op.id)
                } else {
                    dao.incrementAttempts(op.id)
                    failedIds += op.id
                }
            }
        }
        if (failedIds.isNotEmpty()) return Result.retry()
        container.prefs.setLastSyncAt(System.currentTimeMillis())
        return Result.success()
    }

    /** Returns true when Firestore acknowledged the write within the timeout. */
    private suspend fun push(container: tn.cruisetunisie.AppContainer, op: PendingOpEntity): Boolean = try {
        val path = "${op.collection}/${op.docId}"
        withTimeoutOrNull(OP_TIMEOUT_MS) {
            when (op.op) {
                OpType.CREATE, OpType.UPDATE ->
                    container.firestore.set(path, JsonMaps.fromJson(op.payloadJson), merge = true)
                OpType.DELETE -> container.firestore.delete(path)
            }
            true
        } ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val BATCH_SIZE = 50
        const val MAX_ATTEMPTS = 5
        const val OP_TIMEOUT_MS = 15_000L
    }
}
