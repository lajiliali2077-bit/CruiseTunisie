package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.PendingOpEntity
import kotlin.coroutines.cancellation.CancellationException

/** Outcome of one push to the server. */
enum class PushResult {
    /** Acknowledged by the server: the op leaves the queue. */
    OK,

    /** Temporary failure (no network, server unavailable, timeout): try again later. */
    RETRY,

    /** Refused for good (permission denied, not found, invalid data): retrying would never succeed. */
    REJECTED,
}

/** Sends one queued operation to the backend (Firestore in the app, a fake in tests). */
interface RemotePusher {
    suspend fun push(op: PendingOpEntity): PushResult
}

/** The persistent queue of pending operations (Room in the app, a list in tests). */
interface OpStore {
    /** Oldest first, at most [limit] operations. */
    suspend fun all(limit: Int): List<PendingOpEntity>
    suspend fun delete(id: Long)
    suspend fun incrementAttempts(id: Long)
}

/**
 * What one drain did, counted in queued ops: [pushed] sent and acknowledged, [retried] kept for a later
 * attempt, [dropped] removed after too many attempts or a final refusal, [cancelled] removed because they
 * cancelled each other (CREATE then DELETE).
 */
data class DrainReport(
    val pushed: Int = 0,
    val retried: Int = 0,
    val dropped: Int = 0,
    val cancelled: Int = 0,
) {
    val needsRetry: Boolean get() = retried > 0
}

/**
 * Empties the outbox oldest first (SPEC §5.8): reads a batch, coalesces it ([SyncLogic.coalesceGroups]),
 * pushes each resulting op. On the first temporary failure it stops, so later writes are never applied
 * before earlier ones; the caller then schedules a retry with backoff.
 */
class SyncEngine(
    private val store: OpStore,
    private val pusher: RemotePusher,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val mergePayload: (older: String, newer: String) -> String = SyncLogic::mergeJson,
) {

    suspend fun drain(): DrainReport {
        var pushed = 0
        var dropped = 0
        var cancelled = 0
        repeat(MAX_ROUNDS) {
            val batch = store.all(batchSize)
            if (batch.isEmpty()) return DrainReport(pushed, 0, dropped, cancelled)
            for (group in SyncLogic.coalesceGroups(batch, mergePayload)) {
                val op = group.op
                when {
                    op == null -> {
                        group.sourceIds.forEach { store.delete(it) }
                        cancelled += group.sourceIds.size
                    }
                    SyncLogic.shouldDrop(op) -> {
                        group.sourceIds.forEach { store.delete(it) }
                        dropped += group.sourceIds.size
                    }
                    else -> when (safePush(op)) {
                        PushResult.OK -> {
                            group.sourceIds.forEach { store.delete(it) }
                            pushed += group.sourceIds.size
                        }
                        PushResult.REJECTED -> {
                            group.sourceIds.forEach { store.delete(it) }
                            dropped += group.sourceIds.size
                        }
                        PushResult.RETRY -> {
                            group.sourceIds.forEach { store.incrementAttempts(it) }
                            return DrainReport(pushed, group.sourceIds.size, dropped, cancelled)
                        }
                    }
                }
            }
        }
        return DrainReport(pushed, 0, dropped, cancelled)
    }

    /** A pusher that throws is treated as a temporary failure (cancellation is propagated). */
    private suspend fun safePush(op: PendingOpEntity): PushResult = try {
        pusher.push(op)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        PushResult.RETRY
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 50

        /** Safety guard against a store that would never shrink. */
        private const val MAX_ROUNDS = 1_000
    }
}
