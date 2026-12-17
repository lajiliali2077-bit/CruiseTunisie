package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.MessageEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Pure chat presentation rules (SPEC §5.2), testable on the JVM:
 * day separators, runs of consecutive messages from the same sender, composer checks,
 * voice note clocks and the auto-scroll rule.
 */
object ChatFormat {

    /** Two messages from the same sender less than 5 minutes apart belong to the same run. */
    const val RUN_WINDOW_MS = 5 * 60_000L

    /** Longest text message accepted by the composer. */
    const val MAX_TEXT_LENGTH = 2_000

    /** Voice notes: at most 2 minutes, at least 1 second. */
    const val MAX_RECORDING_MS = 120_000L
    const val MIN_RECORDING_MS = 1_000L

    /** The list follows new messages only when the user is at most this many rows above the end. */
    const val NEAR_BOTTOM_ROWS = 2

    enum class Kind { TEXT, IMAGE, AUDIO }

    /** Why the composer is disabled; null means the user can write. */
    enum class ComposerLock { BANNED, NOT_MEMBER }

    enum class TextCheck { OK, BLANK, TOO_LONG }

    /** Label of a day separator; the UI maps Today/Yesterday to French strings. */
    sealed interface DayLabel {
        data object Today : DayLabel
        data object Yesterday : DayLabel
        data class Date(val text: String) : DayLabel
    }

    /** One row of the chat list. */
    sealed interface ChatItem {
        val key: String

        data class DayHeader(val day: LocalDate, val label: DayLabel) : ChatItem {
            override val key: String get() = "day_$day"
        }

        data class Bubble(
            val message: MessageEntity,
            val kind: Kind,
            val mine: Boolean,
            /** First message of a run: shows the sender name (others) and a larger gap above. */
            val firstOfRun: Boolean,
            /** Last message of a run: shows the time below. */
            val lastOfRun: Boolean,
        ) : ChatItem {
            override val key: String get() = message.id
        }
    }

    fun dayKey(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    /** A day separator goes above [current] when it is the first message or the day changed. */
    fun shouldShowHeader(prev: MessageEntity?, current: MessageEntity, zone: ZoneId): Boolean =
        prev == null || dayKey(prev.createdAt, zone) != dayKey(current.createdAt, zone)

    /** [current] starts a new run: other sender, more than 5 minutes later, or a new day. */
    fun startsRun(prev: MessageEntity?, current: MessageEntity, zone: ZoneId): Boolean =
        prev == null ||
            prev.senderId != current.senderId ||
            current.createdAt - prev.createdAt > RUN_WINDOW_MS ||
            shouldShowHeader(prev, current, zone)

    fun dayLabel(epochMs: Long, nowMs: Long, zone: ZoneId): DayLabel {
        val day = dayKey(epochMs, zone)
        val today = dayKey(nowMs, zone)
        return when (day) {
            today -> DayLabel.Today
            today.minusDays(1) -> DayLabel.Yesterday
            else -> DayLabel.Date(DateFormats.formatDate(epochMs, zone))
        }
    }

    fun kindOf(message: MessageEntity): Kind = when {
        !message.audioUrl.isNullOrBlank() -> Kind.AUDIO
        !message.imageUrl.isNullOrBlank() -> Kind.IMAGE
        else -> Kind.TEXT
    }

    /** Builds the rows of the list from messages already sorted by ascending createdAt. */
    fun buildItems(messages: List<MessageEntity>, myUid: String?, nowMs: Long, zone: ZoneId): List<ChatItem> {
        val items = ArrayList<ChatItem>(messages.size + 4)
        messages.forEachIndexed { index, message ->
            val prev = messages.getOrNull(index - 1)
            val next = messages.getOrNull(index + 1)
            if (shouldShowHeader(prev, message, zone)) {
                items += ChatItem.DayHeader(dayKey(message.createdAt, zone), dayLabel(message.createdAt, nowMs, zone))
            }
            items += ChatItem.Bubble(
                message = message,
                kind = kindOf(message),
                mine = myUid != null && message.senderId == myUid,
                firstOfRun = startsRun(prev, message, zone),
                lastOfRun = next == null || startsRun(message, next, zone),
            )
        }
        return items
    }

    fun composerLock(banned: Boolean, isMember: Boolean): ComposerLock? = when {
        banned -> ComposerLock.BANNED
        !isMember -> ComposerLock.NOT_MEMBER
        else -> null
    }

    fun checkText(raw: String): TextCheck {
        val text = raw.trim()
        return when {
            text.isEmpty() -> TextCheck.BLANK
            text.length > MAX_TEXT_LENGTH -> TextCheck.TOO_LONG
            else -> TextCheck.OK
        }
    }

    fun canSend(raw: String): Boolean = checkText(raw) == TextCheck.OK

    fun isRecordingLongEnough(durationMs: Long): Boolean = durationMs >= MIN_RECORDING_MS

    /** Voice note clock "m:ss" ("0:07", "1:42"); negative values give "0:00". */
    fun formatDuration(ms: Long): String {
        val totalSec = ms.coerceAtLeast(0L) / 1000
        return String.format(Locale.FRANCE, "%d:%02d", totalSec / 60, totalSec % 60)
    }

    /** Playback progress in 0..1000 for a LinearProgressIndicator with max = 1000. */
    fun progressPermille(positionMs: Long, durationMs: Long): Int {
        if (durationMs <= 0L) return 0
        return ((positionMs.coerceIn(0L, durationMs) * 1000L) / durationMs).toInt()
    }

    /** True when the last visible row is close enough to the end to follow new messages. */
    fun isNearBottom(lastVisiblePosition: Int, itemCount: Int, rows: Int = NEAR_BOTTOM_ROWS): Boolean =
        itemCount == 0 || lastVisiblePosition < 0 || lastVisiblePosition >= itemCount - 1 - rows
}
