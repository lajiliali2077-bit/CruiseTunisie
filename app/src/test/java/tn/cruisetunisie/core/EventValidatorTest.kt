package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.EventValidator.Step
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.data.remote.RouteResult

class EventValidatorTest {

    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val meeting = Waypoint(36.8065, 10.1815, "Lac 2, Tunis", WaypointKind.MEET)
    private val stop = Waypoint(36.4, 10.6, "Hammamet", WaypointKind.REPOS)
    private val dest = Waypoint(35.8256, 10.6360, "Sousse", WaypointKind.MEET)
    private val route = RouteResult("_p~iF~ps|U_ulLnnqC", 140.0, 120, isFallback = false)

    private fun sortie() = EventDraft(
        type = EventType.SORTIE,
        title = "Sortie côtière",
        description = "Balade du dimanche",
        startAt = now + 24 * hour,
        meeting = meeting,
        waypoints = mutableListOf(stop),
        destination = dest,
        route = route,
    )

    private fun carMeet() = EventDraft(
        type = EventType.CAR_MEET,
        title = "Car meet du Lac",
        startAt = now + 2 * hour,
        meeting = meeting,
    )

    @Test fun validSortieAndCarMeetPass() {
        assertEquals(emptyList<EventError>(), EventValidator.validateAll(sortie(), now))
        assertEquals(emptyList<EventError>(), EventValidator.validateAll(carMeet(), now))
    }

    @Test fun typeRequired() {
        assertEquals(listOf(EventError.TYPE_REQUIRED), EventValidator.validateStep(Step.TYPE, EventDraft(), now))
    }

    @Test fun titleRules() {
        val d = sortie().apply { title = "   " }
        assertEquals(listOf(EventError.TITLE_REQUIRED), EventValidator.validateStep(Step.DETAILS, d, now))
        d.title = "a".repeat(EventValidator.TITLE_MAX + 1)
        assertEquals(listOf(EventError.TITLE_TOO_LONG), EventValidator.validateStep(Step.DETAILS, d, now))
        d.title = "ok"
        d.description = "x".repeat(EventValidator.DESCRIPTION_MAX + 1)
        assertEquals(listOf(EventError.DESCRIPTION_TOO_LONG), EventValidator.validateStep(Step.DETAILS, d, now))
    }

    @Test fun dateRequiredAndNotInPast() {
        val d = sortie().apply { startAt = null }
        assertEquals(listOf(EventError.DATE_REQUIRED), EventValidator.validateStep(Step.DATE, d, now))
        d.startAt = now - 1
        assertEquals(listOf(EventError.DATE_IN_PAST), EventValidator.validateStep(Step.DATE, d, now))
        d.startAt = now
        assertEquals(listOf(EventError.DATE_IN_PAST), EventValidator.validateStep(Step.DATE, d, now))
        d.startAt = now + 60_000
        assertTrue(EventValidator.validateStep(Step.DATE, d, now).isEmpty())
    }

    @Test fun sortieRequiresDestinationAndMeeting() {
        val d = sortie().apply { destination = null }
        assertEquals(listOf(EventError.DESTINATION_REQUIRED), EventValidator.validateStep(Step.PLACES, d, now))
        d.meeting = null
        assertTrue(EventError.MEETING_REQUIRED in EventValidator.validateStep(Step.PLACES, d, now))
    }

    @Test fun carMeetWithStopsDestinationOrRouteIsRefused() {
        assertEquals(
            listOf(EventError.CAR_MEET_HAS_ROUTE),
            EventValidator.validateStep(Step.PLACES, carMeet().apply { waypoints.add(stop) }, now),
        )
        assertEquals(
            listOf(EventError.CAR_MEET_HAS_ROUTE),
            EventValidator.validateStep(Step.PLACES, carMeet().apply { destination = dest }, now),
        )
        assertEquals(
            listOf(EventError.CAR_MEET_HAS_ROUTE),
            EventValidator.validateStep(Step.PLACES, carMeet().apply { this.route = this@EventValidatorTest.route }, now),
        )
    }

    @Test fun groupsVisibilityNeedsAtLeastOneGroup() {
        val d = carMeet().apply { visibility = Visibility.GROUPS }
        assertEquals(listOf(EventError.GROUPS_REQUIRED), EventValidator.validateStep(Step.VISIBILITY, d, now))
        d.groupIds.add("g1")
        assertTrue(EventValidator.validateStep(Step.VISIBILITY, d, now).isEmpty())
    }

    @Test fun capacityRange() {
        val d = carMeet()
        d.capacity = EventValidator.CAPACITY_MIN - 1
        assertEquals(listOf(EventError.CAPACITY_RANGE), EventValidator.validateStep(Step.CAPACITY, d, now))
        d.capacity = EventValidator.CAPACITY_MAX + 1
        assertEquals(listOf(EventError.CAPACITY_RANGE), EventValidator.validateStep(Step.CAPACITY, d, now))
        d.capacity = EventValidator.CAPACITY_MIN
        assertTrue(EventValidator.validateStep(Step.CAPACITY, d, now).isEmpty())
        d.capacity = EventValidator.CAPACITY_MAX
        assertTrue(EventValidator.validateStep(Step.CAPACITY, d, now).isEmpty())
    }

    @Test fun carMeetEntityHasNoWaypointsDestinationOrRoute() {
        // Even if the draft still holds route data from an earlier SORTIE choice.
        val d = sortie().apply { type = EventType.CAR_MEET }
        val e = EventValidator.toEntity(d, "e1", "u1", "Ali", "  ", now)
        assertEquals(EventType.CAR_MEET, e.type)
        assertTrue(e.waypoints.isEmpty())
        assertNull(e.destLat)
        assertNull(e.destLng)
        assertNull(e.destLabel)
        assertNull(e.routePolyline)
        assertNull(e.distanceKm)
        assertNull(e.durationMin)
        assertNull(e.organizerPhone)
    }

    @Test fun sortieEntityKeepsRouteAndOrganizerJoins() {
        val e = EventValidator.toEntity(sortie(), "e2", "u1", "Ali", "+216 20 000 000", now)
        assertEquals(EventType.SORTIE, e.type)
        assertEquals(listOf(stop), e.waypoints)
        assertEquals(dest.lat, e.destLat!!, 1e-9)
        assertEquals(route.polyline, e.routePolyline)
        assertEquals(140.0, e.distanceKm!!, 1e-9)
        assertEquals(now + 24 * hour + 120 * 60_000L, e.endAt)
        assertEquals(listOf("u1"), e.participantIds)
        assertEquals(EventStatus.PLANNED, e.status)
        assertEquals(Visibility.PUBLIC, e.visibility)
        assertTrue(e.groupIds.isEmpty())
    }

    @Test fun publicEventDropsSelectedGroups() {
        val d = carMeet().apply { groupIds.add("g1") }
        assertTrue(EventValidator.toEntity(d, "e3", "u1", "Ali", null, now).groupIds.isEmpty())
        d.visibility = Visibility.GROUPS
        assertEquals(listOf("g1"), EventValidator.toEntity(d, "e3", "u1", "Ali", null, now).groupIds)
    }

    @Test fun routePointsOrder() {
        val pts = EventValidator.routePoints(sortie())
        assertEquals(3, pts.size)
        assertEquals(LatLng(meeting.lat, meeting.lng), pts.first())
        assertEquals(LatLng(dest.lat, dest.lng), pts.last())
        assertEquals(1, EventValidator.routePoints(carMeet().apply { destination = dest }).size)
    }

    @Test fun phoneIsOptional() {
        val d = sortie().apply { organizerPhone = "" }
        assertTrue(EventValidator.validateStep(Step.DETAILS, d, now).isEmpty())
        d.organizerPhone = "   "
        assertTrue(EventValidator.validateStep(Step.DETAILS, d, now).isEmpty())
        assertNull(EventValidator.toEntity(d, "e4", "u1", "Ali", d.organizerPhone, now).organizerPhone)
    }

    @Test fun validPhonesAreNormalized() {
        assertEquals("20123456", EventValidator.normalizePhone("20 123 456"))
        assertEquals("+21620123456", EventValidator.normalizePhone("+216 20 123 456"))
        assertEquals("12345678", EventValidator.normalizePhone("12345678"))
        assertEquals("+123456789012345", EventValidator.normalizePhone("+123456789012345"))
        val d = sortie().apply { organizerPhone = " +216 98 765 432 " }
        assertTrue(EventValidator.validateStep(Step.DETAILS, d, now).isEmpty())
        assertEquals("+21698765432", EventValidator.toEntity(d, "e5", "u1", "Ali", d.organizerPhone, now).organizerPhone)
    }

    @Test fun invalidPhonesAreRejected() {
        listOf("1234567", "1234567890123456", "20-123-456", "+216 2O 123 456", "++21620123456", "2012+3456", "abc")
            .forEach { raw ->
                assertNull(raw, EventValidator.normalizePhone(raw))
                val d = sortie().apply { organizerPhone = raw }
                assertEquals(raw, listOf(EventError.PHONE_INVALID), EventValidator.validateStep(Step.DETAILS, d, now))
                assertTrue(raw, EventError.PHONE_INVALID in EventValidator.validateAll(d, now))
            }
    }
}
