package tn.cruisetunisie.ui.events.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.ui.events.detail.EventDetailLogic.JoinAction
import tn.cruisetunisie.ui.events.detail.EventDetailLogic.Phase
import tn.cruisetunisie.ui.events.detail.EventDetailLogic.StopRole

class EventDetailLogicTest {

    private val start = 1_800_000_000_000L
    private val hour = EventDetailLogic.HOUR_MS

    private fun event(
        type: EventType = EventType.SORTIE,
        status: EventStatus = EventStatus.PLANNED,
        participants: List<String> = emptyList(),
        capacity: Int = 3,
        organizer: String = "org",
    ) = EventEntity(
        id = "e1",
        type = type,
        title = "Cap Bon",
        description = "",
        organizerId = organizer,
        organizerName = "Org",
        visibility = Visibility.PUBLIC,
        startAt = start,
        meetingLat = 36.8,
        meetingLng = 10.2,
        meetingLabel = "Lac 2",
        waypoints = if (type == EventType.SORTIE) listOf(Waypoint(36.7, 10.5, "Café", WaypointKind.REPOS)) else emptyList(),
        destLat = if (type == EventType.SORTIE) 36.85 else null,
        destLng = if (type == EventType.SORTIE) 11.1 else null,
        destLabel = if (type == EventType.SORTIE) "Kélibia" else null,
        capacity = capacity,
        participantIds = participants,
        status = status,
        updatedAt = 0L,
    )

    @Test fun phaseFollowsStatusAndTime() {
        assertEquals(Phase.UPCOMING, EventDetailLogic.phase(event(), start - 1))
        assertEquals(Phase.STARTED, EventDetailLogic.phase(event(), start))
        assertEquals(Phase.ONGOING, EventDetailLogic.phase(event(status = EventStatus.ONGOING), start - hour))
        assertEquals(Phase.DONE, EventDetailLogic.phase(event(status = EventStatus.DONE), start - hour))
        assertEquals(Phase.CANCELLED, EventDetailLogic.phase(event(status = EventStatus.CANCELLED), start - hour))
    }

    @Test fun joinActionDependsOnMembershipAndCapacity() {
        assertEquals(JoinAction.JOIN, EventDetailLogic.joinAction(event(participants = listOf("a")), "me"))
        assertEquals(JoinAction.LEAVE, EventDetailLogic.joinAction(event(participants = listOf("me")), "me"))
        assertEquals(JoinAction.FULL, EventDetailLogic.joinAction(event(participants = listOf("a", "b", "c")), "me"))
        // Already inside a full event: can still leave.
        assertEquals(JoinAction.LEAVE, EventDetailLogic.joinAction(event(participants = listOf("a", "b", "me")), "me"))
        assertEquals(JoinAction.CLOSED, EventDetailLogic.joinAction(event(status = EventStatus.CANCELLED), "me"))
        assertEquals(JoinAction.CLOSED, EventDetailLogic.joinAction(event(status = EventStatus.DONE), "me"))
    }

    @Test fun onlyOrganizerStartsSortieWithinWindow() {
        val e = event()
        assertTrue(EventDetailLogic.canStart(e, "org", banned = false, nowMs = start - 2 * hour))
        assertTrue(EventDetailLogic.canStart(e, "org", banned = false, nowMs = start + hour))
        assertFalse(EventDetailLogic.canStart(e, "org", banned = false, nowMs = start - 2 * hour - 1))
        assertFalse(EventDetailLogic.canStart(e, "org", banned = false, nowMs = start + 6 * hour + 1))
        assertFalse(EventDetailLogic.canStart(e, "other", banned = false, nowMs = start))
        assertFalse(EventDetailLogic.canStart(e, "org", banned = true, nowMs = start))
        assertFalse(EventDetailLogic.canStart(event(type = EventType.CAR_MEET), "org", banned = false, nowMs = start))
        assertFalse(EventDetailLogic.canStart(event(status = EventStatus.ONGOING), "org", banned = false, nowMs = start))
    }

    @Test fun cancelIsForOrganizerOrAdmin() {
        val e = event()
        assertTrue(EventDetailLogic.canCancel(e, "org", Role.MEMBER, banned = false))
        assertTrue(EventDetailLogic.canCancel(e, "admin", Role.ADMIN, banned = false))
        assertFalse(EventDetailLogic.canCancel(e, "other", Role.MEMBER, banned = false))
        assertFalse(EventDetailLogic.canCancel(e, "org", Role.MEMBER, banned = true))
        assertFalse(EventDetailLogic.canCancel(e, null, null, banned = false))
        assertFalse(EventDetailLogic.canCancel(event(status = EventStatus.CANCELLED), "admin", Role.ADMIN, banned = false))
    }

    @Test fun onlyAdminModerates() {
        assertTrue(EventDetailLogic.canModerate(Role.ADMIN))
        assertFalse(EventDetailLogic.canModerate(Role.MEMBER))
        assertFalse(EventDetailLogic.canModerate(null))
    }

    @Test fun stopsOfSortieAndCarMeet() {
        val sortie = EventDetailLogic.stops(event())
        assertEquals(listOf(StopRole.MEETING, StopRole.WAYPOINT, StopRole.DESTINATION), sortie.map { it.role })
        assertEquals(WaypointKind.REPOS, sortie[1].kind)
        val meet = EventDetailLogic.stops(event(type = EventType.CAR_MEET))
        assertEquals(listOf(StopRole.MEETING), meet.map { it.role })
    }

    @Test fun fillRatioIsClamped() {
        assertEquals(0f, EventDetailLogic.fillRatio(event()), 0.0001f)
        assertEquals(2f / 3f, EventDetailLogic.fillRatio(event(participants = listOf("a", "b"))), 0.0001f)
        assertEquals(1f, EventDetailLogic.fillRatio(event(participants = listOf("a", "b", "c", "d"))), 0.0001f)
    }

    @Test fun calendarEndUsesEndThenDurationThenDefault() {
        assertEquals(start + 2 * hour, EventDetailLogic.calendarEnd(event()))
        assertEquals(start + 90 * 60_000L, EventDetailLogic.calendarEnd(event().copy(durationMin = 90)))
        assertEquals(start + 5 * hour, EventDetailLogic.calendarEnd(event().copy(endAt = start + 5 * hour, durationMin = 90)))
    }

    @Test fun durationSplit() {
        assertEquals(1 to 5, EventDetailLogic.splitDuration(65))
        assertEquals(0 to 45, EventDetailLogic.splitDuration(45))
        assertEquals(0 to 0, EventDetailLogic.splitDuration(-3))
    }
}
