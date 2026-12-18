package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.FriendshipEntity

/**
 * Pure rules behind the local notifications (SPEC §5.9), kept free of Android so they run on the JVM.
 * - [delays]: when to fire the 1 h and 15 min reminders of an event.
 * - [isEligible]: an event deserves reminders only if I joined it, it is still planned and not started.
 */
object ReminderPlan {

    /** Minutes before the start at which a reminder is posted. */
    val MINUTES_BEFORE: List<Int> = listOf(60, 15)

    private const val MINUTE_MS = 60_000L

    /**
     * (minutesBefore, delayMs) for each reminder still in the future at [now].
     * A reminder whose time has already passed is skipped (no late "Départ dans 1 h").
     */
    fun delays(startAt: Long, now: Long): List<Pair<Int, Long>> =
        MINUTES_BEFORE.mapNotNull { minutes ->
            val delay = startAt - minutes * MINUTE_MS - now
            if (delay > 0) minutes to delay else null
        }

    /** True when [uid] joined the event, the event is still PLANNED and has not started yet. */
    fun isEligible(participantIds: List<String>, status: EventStatus, startAt: Long, uid: String, now: Long): Boolean =
        uid in participantIds && status == EventStatus.PLANNED && startAt > now

    /**
     * Diff between the reminders already scheduled (eventId -> startAt) and the eligible events
     * (eventId -> startAt): events to (re)schedule (new or moved) and events to cancel (left, cancelled, gone).
     */
    fun diff(scheduled: Map<String, Long>, eligible: Map<String, Long>): ReminderDiff {
        val toSchedule = eligible.filter { (id, start) -> scheduled[id] != start }.keys
        val toCancel = scheduled.keys - eligible.keys
        return ReminderDiff(toSchedule = toSchedule, toCancel = toCancel)
    }
}

data class ReminderDiff(val toSchedule: Set<String>, val toCancel: Set<String>)

/** Pure rules for message and friend request notifications. */
object NotificationRules {

    enum class PreviewKind { TEXT, PHOTO, VOICE }

    /** Stable notification id per target (same group => the new message replaces the previous one). */
    fun stableId(kind: String, targetId: String): Int = "$kind:$targetId".hashCode()

    /** What a chat message contains, for the notification preview. */
    fun previewKind(text: String?, imageUrl: String?, audioUrl: String?): PreviewKind = when {
        !imageUrl.isNullOrBlank() -> PreviewKind.PHOTO
        !audioUrl.isNullOrBlank() -> PreviewKind.VOICE
        else -> PreviewKind.TEXT
    }

    /** A message notification is posted unless notifications are off or that chat is on screen. */
    fun shouldNotifyMessage(groupId: String, visibleGroupId: String?, enabled: Boolean): Boolean =
        enabled && groupId != visibleGroupId

    /**
     * Pending requests addressed to [myUid] that deserve a notification: not already known
     * ([known] = ids seen or notified before) and updated after [since] (old requests synced at login stay silent).
     */
    fun newFriendRequests(
        friendships: List<FriendshipEntity>,
        myUid: String,
        known: Set<String>,
        since: Long,
    ): List<FriendshipEntity> = friendships.filter {
        it.status == FriendStatus.PENDING &&
            it.requesterId != myUid &&
            (it.userA == myUid || it.userB == myUid) &&
            it.id !in known &&
            it.updatedAt >= since
    }
}
