package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.NotificationRules.PreviewKind
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.FriendshipEntity

class ReminderPlanTest {

    private val min = 60_000L
    private val now = 1_800_000_000_000L

    @Test
    fun delays_bothRemindersInFuture() {
        val start = now + 3 * 60 * min
        val d = ReminderPlan.delays(start, now)
        assertEquals(listOf(60 to 120 * min, 15 to 165 * min), d)
    }

    @Test
    fun delays_skipsPassedOneHourReminder() {
        val start = now + 30 * min
        assertEquals(listOf(15 to 15 * min), ReminderPlan.delays(start, now))
    }

    @Test
    fun delays_emptyWhenTooLateOrPast() {
        assertTrue(ReminderPlan.delays(now + 10 * min, now).isEmpty())
        assertTrue(ReminderPlan.delays(now - min, now).isEmpty())
        // exactly at the reminder time: already due, not scheduled
        assertTrue(ReminderPlan.delays(now + 15 * min, now).isEmpty())
    }

    @Test
    fun eligible_onlyJoinedPlannedFuture() {
        val start = now + 60 * min
        assertTrue(ReminderPlan.isEligible(listOf("me", "x"), EventStatus.PLANNED, start, "me", now))
        assertFalse(ReminderPlan.isEligible(listOf("x"), EventStatus.PLANNED, start, "me", now))
        assertFalse(ReminderPlan.isEligible(listOf("me"), EventStatus.CANCELLED, start, "me", now))
        assertFalse(ReminderPlan.isEligible(listOf("me"), EventStatus.ONGOING, start, "me", now))
        assertFalse(ReminderPlan.isEligible(listOf("me"), EventStatus.PLANNED, now - min, "me", now))
    }

    @Test
    fun diff_schedulesNewAndMovedCancelsGone() {
        val scheduled = mapOf("a" to 100L, "b" to 200L, "c" to 300L)
        val eligible = mapOf("a" to 100L, "b" to 250L, "d" to 400L)
        val diff = ReminderPlan.diff(scheduled, eligible)
        assertEquals(setOf("b", "d"), diff.toSchedule)
        assertEquals(setOf("c"), diff.toCancel)
    }

    @Test
    fun diff_idempotentWhenUnchanged() {
        val m = mapOf("a" to 1L)
        val diff = ReminderPlan.diff(m, m)
        assertTrue(diff.toSchedule.isEmpty())
        assertTrue(diff.toCancel.isEmpty())
    }

    @Test
    fun stableId_samePerTargetDifferentPerKind() {
        assertEquals(NotificationRules.stableId("msg", "g1"), NotificationRules.stableId("msg", "g1"))
        assertNotEquals(NotificationRules.stableId("msg", "g1"), NotificationRules.stableId("msg", "g2"))
        assertNotEquals(NotificationRules.stableId("msg", "g1"), NotificationRules.stableId("friend", "g1"))
    }

    @Test
    fun previewKind() {
        assertEquals(PreviewKind.TEXT, NotificationRules.previewKind("salut", null, null))
        assertEquals(PreviewKind.PHOTO, NotificationRules.previewKind(null, "https://img", null))
        assertEquals(PreviewKind.VOICE, NotificationRules.previewKind(null, null, "https://audio"))
        assertEquals(PreviewKind.TEXT, NotificationRules.previewKind("ok", "", ""))
    }

    @Test
    fun shouldNotifyMessage_suppressedWhenChatVisibleOrDisabled() {
        assertTrue(NotificationRules.shouldNotifyMessage("g1", null, true))
        assertTrue(NotificationRules.shouldNotifyMessage("g1", "g2", true))
        assertFalse(NotificationRules.shouldNotifyMessage("g1", "g1", true))
        assertFalse(NotificationRules.shouldNotifyMessage("g1", null, false))
    }

    private fun f(id: String, a: String, b: String, requester: String, status: FriendStatus, at: Long) =
        FriendshipEntity(id = id, userA = a, userB = b, requesterId = requester, status = status, updatedAt = at)

    @Test
    fun newFriendRequests_onlyIncomingPendingUnknownRecent() {
        val list = listOf(
            f("1", "a", "me", "a", FriendStatus.PENDING, now),          // yes
            f("2", "b", "me", "me", FriendStatus.PENDING, now),         // sent by me
            f("3", "c", "me", "c", FriendStatus.ACCEPTED, now),         // already friends
            f("4", "d", "me", "d", FriendStatus.PENDING, now - 10 * min), // old request synced at login
            f("5", "e", "me", "e", FriendStatus.PENDING, now),          // already known
            f("6", "x", "y", "x", FriendStatus.PENDING, now),           // not mine
        )
        val result = NotificationRules.newFriendRequests(list, "me", known = setOf("5"), since = now - min)
        assertEquals(listOf("1"), result.map { it.id })
    }
}
