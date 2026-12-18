package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PendingOpEntity

class SyncLogicTest {

    /** org.json is stubbed on the JVM, so tests merge with a readable fake: "older+newer". */
    private val fakeMerge: (String, String) -> String = { older, newer -> "$older+$newer" }

    private fun op(
        id: Long,
        type: OpType,
        docId: String = "e1",
        collection: String = "events",
        payload: String = "p$id",
        attempts: Int = 0,
    ) = PendingOpEntity(
        id = id, op = type, collection = collection, docId = docId,
        payloadJson = payload, createdAt = id, attempts = attempts,
    )

    @Test
    fun independentDocumentsAreKeptInOrder() {
        val ops = listOf(op(1, OpType.CREATE, "a"), op(2, OpType.UPDATE, "b"), op(3, OpType.DELETE, "c"))
        assertEquals(listOf(1L, 2L, 3L), SyncLogic.coalesce(ops, fakeMerge).map { it.id })
    }

    @Test
    fun sameDocIdInAnotherCollectionIsAnotherDocument() {
        val ops = listOf(op(1, OpType.UPDATE, "x", "events"), op(2, OpType.UPDATE, "x", "posts"))
        assertEquals(2, SyncLogic.coalesce(ops, fakeMerge).size)
    }

    @Test
    fun consecutiveUpdatesAreMergedAtTheFirstPosition() {
        val ops = listOf(op(1, OpType.UPDATE), op(2, OpType.CREATE, "other"), op(3, OpType.UPDATE))
        val groups = SyncLogic.coalesceGroups(ops, fakeMerge)
        assertEquals(2, groups.size)
        assertEquals(OpType.UPDATE, groups[0].op?.op)
        assertEquals("p1+p3", groups[0].op?.payloadJson)
        assertEquals(listOf(1L, 3L), groups[0].sourceIds)
        assertEquals("other", groups[1].op?.docId)
    }

    @Test
    fun createFollowedByUpdatesStaysACreate() {
        val ops = listOf(op(1, OpType.CREATE), op(2, OpType.UPDATE), op(3, OpType.UPDATE))
        val result = SyncLogic.coalesce(ops, fakeMerge)
        assertEquals(1, result.size)
        assertEquals(OpType.CREATE, result[0].op)
        assertEquals("p1+p2+p3", result[0].payloadJson)
    }

    @Test
    fun createThenDeleteCancelsEverything() {
        val ops = listOf(op(1, OpType.CREATE), op(2, OpType.UPDATE), op(3, OpType.DELETE))
        val groups = SyncLogic.coalesceGroups(ops, fakeMerge)
        assertEquals(1, groups.size)
        assertTrue(groups[0].isNoOp)
        assertEquals(listOf(1L, 2L, 3L), groups[0].sourceIds)
        assertTrue(SyncLogic.coalesce(ops, fakeMerge).isEmpty())
    }

    @Test
    fun updateThenDeleteKeepsOnlyTheDeleteAtItsPosition() {
        val ops = listOf(op(1, OpType.UPDATE), op(2, OpType.CREATE, "other"), op(3, OpType.DELETE))
        val groups = SyncLogic.coalesceGroups(ops, fakeMerge)
        assertEquals(listOf("other", "e1"), groups.map { it.op?.docId })
        assertEquals(OpType.DELETE, groups[1].op?.op)
        assertEquals(listOf(1L, 3L), groups[1].sourceIds)
    }

    @Test
    fun recreateAfterDeleteStartsANewChain() {
        val ops = listOf(op(1, OpType.DELETE), op(2, OpType.DELETE), op(3, OpType.CREATE), op(4, OpType.UPDATE))
        val groups = SyncLogic.coalesceGroups(ops, fakeMerge)
        assertEquals(2, groups.size)
        assertEquals(OpType.DELETE, groups[0].op?.op)
        assertEquals(listOf(1L, 2L), groups[0].sourceIds)
        assertEquals(OpType.CREATE, groups[1].op?.op)
        assertEquals("p3+p4", groups[1].op?.payloadJson)
    }

    @Test
    fun createAfterCancelledPairIsPushed() {
        val ops = listOf(op(1, OpType.CREATE), op(2, OpType.DELETE), op(3, OpType.CREATE))
        val result = SyncLogic.coalesce(ops, fakeMerge)
        assertEquals(listOf(3L), result.map { it.id })
    }

    @Test
    fun coalescedOpKeepsTheHighestAttempts() {
        val ops = listOf(op(1, OpType.UPDATE, attempts = 4), op(2, OpType.UPDATE, attempts = 1))
        assertEquals(4, SyncLogic.coalesce(ops, fakeMerge).single().attempts)
    }

    @Test
    fun emptyQueueGivesNothing() {
        assertTrue(SyncLogic.coalesceGroups(emptyList(), fakeMerge).isEmpty())
    }

    @Test
    fun dropAfterMaxAttempts() {
        assertFalse(SyncLogic.shouldDrop(op(1, OpType.UPDATE, attempts = SyncLogic.MAX_ATTEMPTS - 1)))
        assertTrue(SyncLogic.shouldDrop(op(1, OpType.UPDATE, attempts = SyncLogic.MAX_ATTEMPTS)))
    }

    @Test
    fun backoffIsExponentialAndCapped() {
        assertEquals(30_000L, SyncLogic.backoffMs(0))
        assertEquals(60_000L, SyncLogic.backoffMs(1))
        assertEquals(120_000L, SyncLogic.backoffMs(2))
        assertEquals(30 * 60_000L, SyncLogic.backoffMs(10))
        assertEquals(30 * 60_000L, SyncLogic.backoffMs(1_000))
        assertEquals(30_000L, SyncLogic.backoffMs(-3))
    }

    private data class Doc(val name: String, val updatedAt: Long)

    @Test
    fun lastWriteWinsOnUpdatedAt() {
        val local = Doc("local", 200)
        assertSame(local, SyncLogic.lastWriteWins(local, Doc("old remote", 100)) { it.updatedAt })
        val newer = Doc("new remote", 300)
        assertSame(newer, SyncLogic.lastWriteWins(local, newer) { it.updatedAt })
        val tie = Doc("same time", 200)
        assertSame(tie, SyncLogic.lastWriteWins(local, tie) { it.updatedAt })
        val first = Doc("first", 1)
        assertSame(first, SyncLogic.lastWriteWins(null, first) { it.updatedAt })
    }

    @Test
    fun noOpGroupHasNoOperation() {
        assertNull(CoalescedOp(null, listOf(1L)).op)
        assertTrue(CoalescedOp(null, listOf(1L)).isNoOp)
    }
}
