package tn.cruisetunisie.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.withTimeoutOrNull
import tn.cruisetunisie.CruiseApp
import tn.cruisetunisie.core.OpStore
import tn.cruisetunisie.core.PushResult
import tn.cruisetunisie.core.RemotePusher
import tn.cruisetunisie.core.SyncEngine
import tn.cruisetunisie.core.SyncLogic
import tn.cruisetunisie.data.local.dao.PendingOpDao
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PendingOpEntity
import tn.cruisetunisie.data.remote.FirestoreDataSource
import tn.cruisetunisie.data.remote.JsonMaps
import kotlin.coroutines.cancellation.CancellationException

/**
 * Background worker that empties the offline queue (outbox) into Firestore through [SyncEngine]
 * (coalescing, drop after [SyncLogic.MAX_ATTEMPTS], final refusals removed). Any temporary failure makes
 * WorkManager retry with exponential backoff; a full success records the last sync time.
 * Without Firebase the app stays in local mode and the queue is kept.
 */
class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as CruiseApp).container
        if (!container.firebase.isConfigured) return Result.success()

        val engine = SyncEngine(RoomOpStore(container.db.pendingOpDao()), FirestorePusher(container.firestore))
        val report = engine.drain()
        if (report.pushed + report.dropped + report.cancelled > 0 || report.needsRetry) {
            Log.i(TAG, "sync: $report (next backoff ${SyncLogic.backoffMs(runAttemptCount)} ms)")
        }
        if (report.needsRetry) return Result.retry()
        container.prefs.setLastSyncAt(System.currentTimeMillis())
        return Result.success()
    }

    private companion object {
        const val TAG = "SyncWorker"
    }
}

/** Room adapter of the queue used by [SyncEngine]. */
internal class RoomOpStore(private val dao: PendingOpDao) : OpStore {
    override suspend fun all(limit: Int): List<PendingOpEntity> = dao.getAll(limit)
    override suspend fun delete(id: Long) = dao.delete(id)
    override suspend fun incrementAttempts(id: Long) = dao.incrementAttempts(id)
}

/**
 * Firestore adapter: CREATE/UPDATE = set(merge) of the payload, DELETE = delete.
 * PERMISSION_DENIED / NOT_FOUND / INVALID_ARGUMENT can never succeed later -> REJECTED (op removed, logged);
 * no network, unavailable server, timeout or anything else -> RETRY.
 */
internal class FirestorePusher(private val firestore: FirestoreDataSource) : RemotePusher {

    override suspend fun push(op: PendingOpEntity): PushResult = try {
        val path = "${op.collection}/${op.docId}"
        withTimeoutOrNull(OP_TIMEOUT_MS) {
            when (op.op) {
                OpType.CREATE, OpType.UPDATE ->
                    firestore.set(path, JsonMaps.fromJson(op.payloadJson), merge = true)
                OpType.DELETE -> firestore.delete(path)
            }
            PushResult.OK
        } ?: PushResult.RETRY
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            FirebaseFirestoreException.Code.NOT_FOUND,
            FirebaseFirestoreException.Code.INVALID_ARGUMENT -> {
                Log.w(TAG, "op ${op.id} ${op.op} ${op.collection}/${op.docId} rejected: ${e.code}")
                PushResult.REJECTED
            }
            else -> PushResult.RETRY
        }
    } catch (_: Exception) {
        PushResult.RETRY
    }

    private companion object {
        const val TAG = "SyncWorker"
        const val OP_TIMEOUT_MS = 15_000L
    }
}
