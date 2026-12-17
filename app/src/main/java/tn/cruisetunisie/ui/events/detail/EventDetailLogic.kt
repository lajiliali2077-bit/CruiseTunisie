package tn.cruisetunisie.ui.events.detail

import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind

/**
 * Rules of the event detail screen (SPEC §5.3), in plain Kotlin so they are tested on the JVM:
 * what the countdown shows, which join button is offered, who may start / cancel / hide.
 */
object EventDetailLogic {

    const val HOUR_MS = 3_600_000L

    /** The organizer may start a SORTIE from 2 h before its start... */
    const val START_WINDOW_BEFORE_MS = 2 * HOUR_MS

    /** ...until 6 h after (a late departure stays possible). */
    const val START_WINDOW_AFTER_MS = 6 * HOUR_MS

    /** Default length used for the calendar entry when the event has no end time nor duration. */
    const val DEFAULT_DURATION_MS = 2 * HOUR_MS

    /** What the countdown panel shows. */
    enum class Phase { UPCOMING, STARTED, ONGOING, DONE, CANCELLED }

    /** The single action offered by the bottom button. */
    enum class JoinAction { JOIN, LEAVE, FULL, CLOSED }

    fun phase(event: EventEntity, nowMs: Long): Phase = when (event.status) {
        EventStatus.CANCELLED -> Phase.CANCELLED
        EventStatus.DONE -> Phase.DONE
        EventStatus.ONGOING -> Phase.ONGOING
        EventStatus.PLANNED -> if (nowMs < event.startAt) Phase.UPCOMING else Phase.STARTED
    }

    fun joinAction(event: EventEntity, uid: String?): JoinAction = when {
        event.status == EventStatus.CANCELLED || event.status == EventStatus.DONE -> JoinAction.CLOSED
        uid != null && uid in event.participantIds -> JoinAction.LEAVE
        event.participantIds.size >= event.capacity -> JoinAction.FULL
        else -> JoinAction.JOIN
    }

    /** « Démarrer la sortie »: organizer (not banned) of a PLANNED SORTIE, close to its start time. */
    fun canStart(event: EventEntity, uid: String?, banned: Boolean, nowMs: Long): Boolean =
        uid != null && !banned &&
            event.organizerId == uid &&
            event.type == EventType.SORTIE &&
            event.status == EventStatus.PLANNED &&
            nowMs >= event.startAt - START_WINDOW_BEFORE_MS &&
            nowMs <= event.startAt + START_WINDOW_AFTER_MS

    /** « Annuler l'événement »: organizer (not banned) or admin, while the event is not over. */
    fun canCancel(event: EventEntity, uid: String?, role: Role?, banned: Boolean): Boolean {
        if (uid == null || role == null) return false
        if (event.status == EventStatus.CANCELLED || event.status == EventStatus.DONE) return false
        return role == Role.ADMIN || (event.organizerId == uid && !banned)
    }

    /** « Masquer » / « Afficher »: admin only. */
    fun canModerate(role: Role?): Boolean = role == Role.ADMIN

    /** 0..1 fill of the capacity bar. */
    fun fillRatio(event: EventEntity): Float =
        if (event.capacity <= 0) 1f else (event.participantIds.size.toFloat() / event.capacity).coerceIn(0f, 1f)

    /** End of the calendar entry: endAt, else start + route duration, else start + 2 h. */
    fun calendarEnd(event: EventEntity): Long =
        event.endAt?.takeIf { it > event.startAt }
            ?: event.durationMin?.takeIf { it > 0 }?.let { event.startAt + it * 60_000L }
            ?: (event.startAt + DEFAULT_DURATION_MS)

    /** Ordered stops shown on the route line: meeting point, waypoints, destination (SORTIE only). */
    fun stops(event: EventEntity): List<Stop> {
        val list = mutableListOf(
            Stop(LatLng(event.meetingLat, event.meetingLng), event.meetingLabel, StopRole.MEETING, null),
        )
        if (event.type == EventType.SORTIE) {
            event.waypoints.forEach { w: Waypoint ->
                list += Stop(LatLng(w.lat, w.lng), w.label, StopRole.WAYPOINT, w.kind)
            }
            val dLat = event.destLat
            val dLng = event.destLng
            if (dLat != null && dLng != null) {
                list += Stop(LatLng(dLat, dLng), event.destLabel.orEmpty(), StopRole.DESTINATION, null)
            }
        }
        return list
    }

    enum class StopRole { MEETING, WAYPOINT, DESTINATION }

    data class Stop(val point: LatLng, val label: String, val role: StopRole, val kind: WaypointKind?)

    /** Route duration split for display: (hours, minutes). */
    fun splitDuration(totalMin: Int): Pair<Int, Int> {
        val safe = totalMin.coerceAtLeast(0)
        return safe / 60 to safe % 60
    }
}
