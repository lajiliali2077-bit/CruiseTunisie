package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.ChatFormat.ChatItem
import tn.cruisetunisie.data.local.entities.MessageEntity
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ChatFormatTest {

    private val tunis: ZoneId = ZoneId.of("Africa/Tunis")
    private val now = at(2026, 12, 17, 20, 0)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int = 0): Long =
        ZonedDateTime.of(y, m, d, h, min, s, 0, tunis).toInstant().toEpochMilli()

    private fun msg(
        id: String,
        sender: String,
        createdAt: Long,
        text: String? = "salut",
        audio: String? = null,
        image: String? = null,
    ) = MessageEntity(
        id = id, groupId = "g1", senderId = sender, senderName = sender.uppercase(),
        text = text, audioUrl = audio, imageUrl = image, createdAt = createdAt, updatedAt = createdAt,
    )

    @Test fun dayKeyUsesTheZone() {
        // 23:30 in Tunis on 17 Dec is still 17 Dec locally, even though it is 22:30 UTC.
        assertEquals(LocalDate.of(2026, 12, 17), ChatFormat.dayKey(at(2026, 12, 17, 23, 30), tunis))
        assertEquals(LocalDate.of(2026, 12, 18), ChatFormat.dayKey(at(2026, 12, 18, 0, 10), tunis))
    }

    @Test fun headerOnFirstMessageAndOnDayChange() {
        val a = msg("a", "u1", at(2026, 12, 16, 23, 58))
        val b = msg("b", "u1", at(2026, 12, 17, 0, 1))
        val c = msg("c", "u1", at(2026, 12, 17, 0, 2))
        assertTrue(ChatFormat.shouldShowHeader(null, a, tunis))
        assertTrue(ChatFormat.shouldShowHeader(a, b, tunis))
        assertFalse(ChatFormat.shouldShowHeader(b, c, tunis))
    }

    @Test fun runsSplitOnSenderGapAndDay() {
        val a = msg("a", "u1", at(2026, 12, 17, 10, 0))
        val sameRun = msg("b", "u1", at(2026, 12, 17, 10, 5)) // exactly 5 min: same run
        val tooLate = msg("c", "u1", at(2026, 12, 17, 10, 10, 1)) // > 5 min after b
        val other = msg("d", "u2", at(2026, 12, 17, 10, 10, 30))
        assertTrue(ChatFormat.startsRun(null, a, tunis))
        assertFalse(ChatFormat.startsRun(a, sameRun, tunis))
        assertTrue(ChatFormat.startsRun(sameRun, tooLate, tunis))
        assertTrue(ChatFormat.startsRun(tooLate, other, tunis))
        // Same sender one minute apart but across midnight: new run.
        assertTrue(
            ChatFormat.startsRun(msg("e", "u1", at(2026, 12, 16, 23, 59, 30)), msg("f", "u1", at(2026, 12, 17, 0, 0, 10)), tunis),
        )
    }

    @Test fun dayLabels() {
        assertEquals(ChatFormat.DayLabel.Today, ChatFormat.dayLabel(at(2026, 12, 17, 0, 5), now, tunis))
        assertEquals(ChatFormat.DayLabel.Yesterday, ChatFormat.dayLabel(at(2026, 12, 16, 23, 59), now, tunis))
        assertEquals(ChatFormat.DayLabel.Date("15 déc. 2026"), ChatFormat.dayLabel(at(2026, 12, 15, 12, 0), now, tunis))
        assertEquals(ChatFormat.DayLabel.Date("1 janv. 2026"), ChatFormat.dayLabel(at(2026, 1, 1, 12, 0), now, tunis))
    }

    @Test fun kindPrefersAudioThenImage() {
        assertEquals(ChatFormat.Kind.TEXT, ChatFormat.kindOf(msg("a", "u", 0L)))
        assertEquals(ChatFormat.Kind.IMAGE, ChatFormat.kindOf(msg("a", "u", 0L, text = null, image = "https://x/p.jpg")))
        assertEquals(ChatFormat.Kind.AUDIO, ChatFormat.kindOf(msg("a", "u", 0L, text = null, audio = "https://x/v.m4a")))
        assertEquals(ChatFormat.Kind.TEXT, ChatFormat.kindOf(msg("a", "u", 0L, image = " ")))
    }

    @Test fun buildItemsInsertsHeadersAndRunFlags() {
        val messages = listOf(
            msg("1", "u2", at(2026, 12, 16, 21, 0)),
            msg("2", "u2", at(2026, 12, 16, 21, 2)),
            msg("3", "me", at(2026, 12, 17, 9, 0), text = null, image = "https://x/p.jpg"),
            msg("4", "me", at(2026, 12, 17, 9, 1), text = null, audio = "https://x/v.m4a"),
            msg("5", "u2", at(2026, 12, 17, 9, 3)),
        )
        val items = ChatFormat.buildItems(messages, "me", now, tunis)
        assertEquals(7, items.size)

        val yesterday = items[0] as ChatItem.DayHeader
        assertEquals(ChatFormat.DayLabel.Yesterday, yesterday.label)
        assertEquals("day_2026-12-16", yesterday.key)

        val b1 = items[1] as ChatItem.Bubble
        val b2 = items[2] as ChatItem.Bubble
        assertTrue(b1.firstOfRun && !b1.lastOfRun && !b1.mine)
        assertTrue(!b2.firstOfRun && b2.lastOfRun)

        assertEquals(ChatFormat.DayLabel.Today, (items[3] as ChatItem.DayHeader).label)

        val b3 = items[4] as ChatItem.Bubble
        val b4 = items[5] as ChatItem.Bubble
        val b5 = items[6] as ChatItem.Bubble
        assertTrue(b3.mine && b3.firstOfRun && !b3.lastOfRun && b3.kind == ChatFormat.Kind.IMAGE)
        assertTrue(b4.mine && !b4.firstOfRun && b4.lastOfRun && b4.kind == ChatFormat.Kind.AUDIO)
        assertTrue(!b5.mine && b5.firstOfRun && b5.lastOfRun)
        assertEquals("5", b5.key)
    }

    @Test fun buildItemsWithoutUserMarksNothingAsMine() {
        val items = ChatFormat.buildItems(listOf(msg("1", "me", now)), null, now, tunis)
        assertFalse((items[1] as ChatItem.Bubble).mine)
        assertTrue(ChatFormat.buildItems(emptyList(), "me", now, tunis).isEmpty())
    }

    @Test fun composerLockBannedFirst() {
        assertEquals(ChatFormat.ComposerLock.BANNED, ChatFormat.composerLock(banned = true, isMember = true))
        assertEquals(ChatFormat.ComposerLock.BANNED, ChatFormat.composerLock(banned = true, isMember = false))
        assertEquals(ChatFormat.ComposerLock.NOT_MEMBER, ChatFormat.composerLock(banned = false, isMember = false))
        assertNull(ChatFormat.composerLock(banned = false, isMember = true))
    }

    @Test fun textChecks() {
        assertEquals(ChatFormat.TextCheck.BLANK, ChatFormat.checkText("   \n "))
        assertEquals(ChatFormat.TextCheck.OK, ChatFormat.checkText("  Rendez-vous à 19h  "))
        assertEquals(ChatFormat.TextCheck.OK, ChatFormat.checkText("a".repeat(ChatFormat.MAX_TEXT_LENGTH)))
        assertEquals(ChatFormat.TextCheck.TOO_LONG, ChatFormat.checkText("a".repeat(ChatFormat.MAX_TEXT_LENGTH + 1)))
        assertTrue(ChatFormat.canSend("ok"))
        assertFalse(ChatFormat.canSend(""))
    }

    @Test fun recordingLength() {
        assertFalse(ChatFormat.isRecordingLongEnough(999))
        assertTrue(ChatFormat.isRecordingLongEnough(1_000))
    }

    @Test fun durationClock() {
        assertEquals("0:00", ChatFormat.formatDuration(-5))
        assertEquals("0:07", ChatFormat.formatDuration(7_900))
        assertEquals("1:42", ChatFormat.formatDuration(102_000))
        assertEquals("2:00", ChatFormat.formatDuration(ChatFormat.MAX_RECORDING_MS))
    }

    @Test fun progress() {
        assertEquals(0, ChatFormat.progressPermille(500, 0))
        assertEquals(500, ChatFormat.progressPermille(5_000, 10_000))
        assertEquals(1000, ChatFormat.progressPermille(12_000, 10_000))
        assertEquals(0, ChatFormat.progressPermille(-3, 10_000))
    }

    @Test fun nearBottom() {
        assertTrue(ChatFormat.isNearBottom(-1, 0))
        assertTrue(ChatFormat.isNearBottom(9, 10))
        assertTrue(ChatFormat.isNearBottom(7, 10))
        assertFalse(ChatFormat.isNearBottom(6, 10))
    }
}
