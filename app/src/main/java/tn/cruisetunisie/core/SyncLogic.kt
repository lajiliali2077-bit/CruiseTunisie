package tn.cruisetunisie.core

import org.json.JSONObject
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PendingOpEntity

/**
 * One operation to push after coalescing, with the ids of every queued op it replaces.
 * [op] == null means the queued ops cancel each other (CREATE then DELETE of a document never pushed):
 * nothing is sent, the source ops are simply removed from the queue.
 */
data class CoalescedOp(val op: PendingOpEntity?, val sourceIds: List<Long>) {
    val isNoOp: Boolean get() = op == null
}

/**
 * Pure rules of the offline queue (outbox) and of conflict resolution, kept free of Android so they run
 * as plain JVM unit tests (SPEC §5.8).
 */
object SyncLogic {

    /** After this many failed pushes an operation is dropped (it would block the queue forever). */
    const val MAX_ATTEMPTS = 5

    private const val BASE_BACKOFF_MS = 30_000L
    private const val MAX_BACKOFF_MS = 30 * 60_000L

    /** Coalesced operations only (the cancelled pairs are left out). */
    fun coalesce(
        ops: List<PendingOpEntity>,
        mergePayload: (older: String, newer: String) -> String = ::mergeJson,
    ): List<PendingOpEntity> = coalesceGroups(ops, mergePayload).mapNotNull { it.op }

    /**
     * Reduces the queue, per document (collection + docId), keeping the global order:
     * - CREATE/UPDATE followed by UPDATE: one op (type of the first), payloads merged (newer keys win),
     *   placed at the position of the first op;
     * - CREATE ... then DELETE: nothing to push (the document never reached the server);
     * - UPDATE ... then DELETE: only the DELETE, at its own position;
     * - DELETE then DELETE: one DELETE; CREATE/UPDATE after a DELETE starts a new chain.
     * A coalesced op carries the highest attempts count of its sources.
     */
    fun coalesceGroups(
        ops: List<PendingOpEntity>,
        mergePayload: (older: String, newer: String) -> String = ::mergeJson,
    ): List<CoalescedOp> {
        val out = ArrayList<CoalescedOp>(ops.size)
        val openChain = HashMap<String, Int>() // document key -> index in out of its open chain
        for (op in ops) {
            val key = "${op.collection}|${op.docId}"
            val index = openChain[key]
            val current = index?.let { out[it] }
            val currentOp = current?.op
            when {
                index == null || current == null || currentOp == null -> {
                    out += CoalescedOp(op, listOf(op.id))
                    openChain[key] = out.lastIndex
                }
                op.op == OpType.DELETE -> when (currentOp.op) {
                    OpType.CREATE -> {
                        out[index] = CoalescedOp(null, current.sourceIds + op.id)
                        openChain.remove(key)
                    }
                    OpType.DELETE -> out[index] = CoalescedOp(
                        currentOp.copy(attempts = maxOf(currentOp.attempts, op.attempts)),
                        current.sourceIds + op.id,
                    )
                    OpType.UPDATE -> {
                        out[index] = EMPTY // moved to the DELETE's position
                        out += CoalescedOp(
                            op.copy(attempts = maxOf(currentOp.attempts, op.attempts)),
                            current.sourceIds + op.id,
                        )
                        openChain[key] = out.lastIndex
                    }
                }
                currentOp.op == OpType.DELETE -> {
                    out += CoalescedOp(op, listOf(op.id))
                    openChain[key] = out.lastIndex
                }
                else -> out[index] = CoalescedOp(
                    currentOp.copy(
                        payloadJson = mergePayload(currentOp.payloadJson, op.payloadJson),
                        attempts = maxOf(currentOp.attempts, op.attempts),
                    ),
                    current.sourceIds + op.id,
                )
            }
        }
        return out.filterNot { it.op == null && it.sourceIds.isEmpty() }
    }

    /** True when the operation failed too many times and must leave the queue. */
    fun shouldDrop(op: PendingOpEntity): Boolean = op.attempts >= MAX_ATTEMPTS

    /** Exponential backoff: 30 s, 1 min, 2 min, 4 min... capped at 30 min (same base as WorkManager's policy). */
    fun backoffMs(attempts: Int): Long {
        val n = attempts.coerceIn(0, 20)
        return (BASE_BACKOFF_MS shl n).coerceAtMost(MAX_BACKOFF_MS)
    }

    /** Last-write-wins: the remote copy wins when there is no local copy or it is at least as recent. */
    fun <T> lastWriteWins(local: T?, remote: T, updatedAt: (T) -> Long): T =
        if (local == null || updatedAt(remote) >= updatedAt(local)) remote else local

    /** Shallow merge of two JSON objects: keys of [newer] overwrite those of [older]. */
    fun mergeJson(older: String, newer: String): String = try {
        val merged = JSONObject(older)
        val incoming = JSONObject(newer)
        val keys = incoming.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            merged.put(k, incoming.get(k))
        }
        merged.toString()
    } catch (_: Exception) {
        newer
    }

    private val EMPTY = CoalescedOp(null, emptyList())
}
