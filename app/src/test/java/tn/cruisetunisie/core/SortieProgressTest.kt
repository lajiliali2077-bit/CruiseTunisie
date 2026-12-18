package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind

class SortieProgressTest {

    // About 111 m per 0.001 degree of latitude.
    private val base = LatLng(36.8000, 10.1800)
    private val stops = listOf(
        Stop("Café", LatLng(36.8000, 10.1800)),
        Stop("Belvédère", LatLng(36.8500, 10.1800)),
        Stop("Sidi Bou Saïd", LatLng(36.8700, 10.3400)),
    )

    private fun event(type: EventType, waypoints: List<Waypoint>, dest: LatLng?) = EventEntity(
        id = "e1",
        type = type,
        title = "Balade",
        description = "",
        organizerId = "org",
        organizerName = "Org",
        visibility = Visibility.PUBLIC,
        startAt = 0L,
        meetingLat = base.lat,
        meetingLng = base.lng,
        meetingLabel = "Départ",
        waypoints = waypoints,
        destLat = dest?.lat,
        destLng = dest?.lng,
        destLabel = dest?.let { "Arrivée" },
        capacity = 10,
        updatedAt = 0L,
    )

    @Test
    fun carMeetHasNoStops() {
        val meet = event(EventType.CAR_MEET, emptyList(), null)
        assertTrue(SortieProgress.stopsOf(meet).isEmpty())
    }

    @Test
    fun sortieStopsAreWaypointsInOrderThenDestination() {
        val wps = listOf(
            Waypoint(36.81, 10.18, "Pause", WaypointKind.REPOS),
            Waypoint(36.82, 10.19, "Photo", WaypointKind.PHOTO),
        )
        val result = SortieProgress.stopsOf(event(EventType.SORTIE, wps, LatLng(36.9, 10.3)))
        assertEquals(listOf("Pause", "Photo", "Arrivée"), result.map { it.label })
        assertEquals(LatLng(36.9, 10.3), result.last().point)
    }

    @Test
    fun stopWithin300MetersIsReached() {
        val pos = LatLng(base.lat + 0.002, base.lng) // about 222 m
        assertEquals(setOf(0), SortieProgress.update(emptySet(), stops, pos))
    }

    @Test
    fun stopBeyond300MetersIsNotReached() {
        val pos = LatLng(base.lat + 0.003, base.lng) // about 333 m
        assertTrue(SortieProgress.update(emptySet(), stops, pos).isEmpty())
    }

    @Test
    fun reachedStopsStayReachedWhenMovingAway() {
        val first = SortieProgress.update(emptySet(), stops, base)
        val later = SortieProgress.update(first, stops, LatLng(36.8500, 10.1801))
        assertEquals(setOf(0, 1), later)
    }

    @Test
    fun newlyReachedListsOnlyNewIndicesInOrder() {
        assertEquals(listOf(1, 2), SortieProgress.newlyReached(setOf(0), setOf(2, 0, 1)))
        assertTrue(SortieProgress.newlyReached(setOf(0, 1), setOf(0, 1)).isEmpty())
    }

    @Test
    fun fractionOfStopsReached() {
        assertEquals(0f, SortieProgress.fraction(emptySet(), 3), 0.0001f)
        assertEquals(2f / 3f, SortieProgress.fraction(setOf(0, 2), 3), 0.0001f)
        assertEquals(1f, SortieProgress.fraction(setOf(0, 1, 2), 3), 0.0001f)
    }

    @Test
    fun fractionWithoutStopsIsZeroAndIgnoresOutOfRangeIndices() {
        assertEquals(0f, SortieProgress.fraction(setOf(0), 0), 0.0001f)
        assertEquals(0.5f, SortieProgress.fraction(setOf(1, 5), 2), 0.0001f)
    }
}
