package tn.cruisetunisie.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PendingOpEntity

class SyncEngineTest {

    /** In-memory queue, oldest first like the Room DAO. */
    private class FakeStore(ops: List<PendingOpEntity>) : OpStore {
        val ops = ops.toMutableList()
        override suspend fun all(limit: Int) = ops.sortedWith(compareBy({ it.createdAt }, { it.id })).take(limit)
        override suspend fun delete(id: Long) { ops.removeAll { it.id == id } }
        override suspend fun incrementAttempts(id: Long) {
            val i = ops.indexOfFirst { it.id == id }
            if (i >= 0) ops[i] = ops[i].copy(attempts = ops[i].attempts + 1)
        }
        fun attemptsOf(id: Long) = ops.first { it.id == id }.attempts
    }

    /** Records pushed ops and answers with [answer] (per docId), OK by default. */
    private class FakePusher(val answer: (PendingOpEntity) -> PushResult = { PushResult.OK }) : RemotePusher {
        val pushed = mutableListOf<PendingOpEntity>()
        override suspend fun push(op: PendingOpEntity): PushResult {
            pushed += op
            return answer(op)
        }
    }

    private val fakeMerge: (String, String) -> String = { older, newer -> "$older+$newer" }

    private fun op(id: Long, type: OpType, docId: String = "d$id", payload: String = "p$id", attempts: Int = 0) =
        PendingOpEntity(
            id = id, op = type, collection = "events", docId = docId,
            payloadJson = payload, createdAt = id, attempts = attempts,
        )

    private fun engine(store: OpStore, pusher: RemotePusher, batch: Int = 50) =
        SyncEngine(store, pusher, batch, fakeMerge)

    @Test
    fun emptyQueueDoesNothing() = runTest {
        val report = engine(FakeStore(emptyList()), FakePusher()).drain()
        assertEquals(DrainReport(), report)
        assertFalse(report.needsRetry)
    }

    @Test
    fun allOpsPushedOldestFirstAndRemoved() = runTest {
        val store = FakeStore(listOf(op(2, OpType.UPDATE), op(1, OpType.CREATE), op(3, OpType.DELETE)))
        val pusher = FakePusher()
        val report = engine(store, pusher).drain()
        assertEquals(listOf(1L, 2L, 3L), pusher.pushed.map { it.id })
        assertEquals(3, report.pushed)
        assertTrue(store.ops.isEmpty())
    }

    @Test
    fun updatesOfOneDocumentArePushedOnce() = runTest {
        val store = FakeStore(listOf(op(1, OpType.UPDATE, "e"), op(2, OpType.UPDATE, "e")))
        val pusher = FakePusher()
        val report = engine(store, pusher).drain()
        assertEquals(1, pusher.pushed.size)
        assertEquals("p1+p2", pusher.pushed[0].payloadJson)
        assertEquals(2, report.pushed)
        assertTrue(store.ops.isEmpty())
    }

    @Test
    fun createThenDeleteIsNeverSent() = runTest {
        val store = FakeStore(listOf(op(1, OpType.CREATE, "e"), op(2, OpType.DELETE, "e")))
        val pusher = FakePusher()
        val report = engine(store, pusher).drain()
        assertTrue(pusher.pushed.isEmpty())
        assertEquals(2, report.cancelled)
        assertTrue(store.ops.isEmpty())
    }

    @Test
    fun retryStopsTheDrainAndKeepsOrder() = runTest {
        val store = FakeStore(listOf(op(1, OpType.CREATE), op(2, OpType.CREATE), op(3, OpType.CREATE)))
        val pusher = FakePusher { if (it.id == 2L) PushResult.RETRY else PushResult.OK }
        val report = engine(store, pusher).drain()
        assertEquals(listOf(1L, 2L), pusher.pushed.map { it.id }) // op 3 never overtakes op 2
        assertEquals(1, report.pushed)
        assertEquals(1, report.retried)
        assertTrue(report.needsRetry)
        assertEquals(listOf(2L, 3L), store.ops.map { it.id })
        assertEquals(1, store.attemptsOf(2))
        assertEquals(0, store.attemptsOf(3))
    }

    @Test
    fun retryOfAMergedOpCountsEverySource() = runTest {
        val store = FakeStore(listOf(op(1, OpType.UPDATE, "e"), op(2, OpType.UPDATE, "e")))
        val report = engine(store, FakePusher { PushResult.RETRY }).drain()
        assertEquals(2, report.retried)
        assertEquals(1, store.attemptsOf(1))
        assertEquals(1, store.attemptsOf(2))
    }

    @Test
    fun rejectedOpIsDroppedAndTheRestContinues() = runTest {
        val store = FakeStore(listOf(op(1, OpType.UPDATE), op(2, OpType.UPDATE)))
        val pusher = FakePusher { if (it.id == 1L) PushResult.REJECTED else PushResult.OK }
        val report = engine(store, pusher).drain()
        assertEquals(1, report.dropped)
        assertEquals(1, report.pushed)
        assertFalse(report.needsRetry)
        assertTrue(store.ops.isEmpty())
    }

    @Test
    fun opAtMaxAttemptsIsDroppedWithoutPushing() = runTest {
        val store = FakeStore(listOf(op(1, OpType.UPDATE, attempts = SyncLogic.MAX_ATTEMPTS), op(2, OpType.UPDATE)))
        val pusher = FakePusher()
        val report = engine(store, pusher).drain()
        assertEquals(listOf(2L), pusher.pushed.map { it.id })
        assertEquals(1, report.dropped)
        assertTrue(store.ops.isEmpty())
    }

    @Test
    fun failingOpIsDroppedAfterMaxAttemptsAcrossDrains() = runTest {
        val store = FakeStore(listOf(op(1, OpType.UPDATE)))
        val pusher = FakePusher { PushResult.RETRY }
        repeat(SyncLogic.MAX_ATTEMPTS) { assertTrue(engine(store, pusher).drain().needsRetry) }
        assertEquals(SyncLogic.MAX_ATTEMPTS, store.attemptsOf(1))
        val last = engine(store, pusher).drain()
        assertEquals(1, last.dropped)
        assertFalse(last.needsRetry)
        assertTrue(store.ops.isEmpty())
        assertEquals(SyncLogic.MAX_ATTEMPTS, pusher.pushed.size)
    }

    @Test
    fun throwingPusherIsATemporaryFailure() = runTest {
        val store = FakeStore(listOf(op(1, OpType.CREATE)))
        val pusher = object : RemotePusher {
            override suspend fun push(op: PendingOpEntity): PushResult = throw IllegalStateException("boom")
        }
        val report = engine(store, pusher).drain()
        assertEquals(1, report.retried)
        assertEquals(1, store.attemptsOf(1))
    }

    @Test
    fun queueLargerThanABatchIsFullyDrained() = runTest {
        val store = FakeStore((1L..120L).map { op(it, OpType.CREATE) })
        val pusher = FakePusher()
        val report = engine(store, pusher, batch = 50).drain()
        assertEquals(120, report.pushed)
        assertEquals((1L..120L).toList(), pusher.pushed.map { it.id })
        assertTrue(store.ops.isEmpty())
    }
}
