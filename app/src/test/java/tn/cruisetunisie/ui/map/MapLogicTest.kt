package tn.cruisetunisie.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.FriendLocationEntity
import tn.cruisetunisie.data.local.entities.Visibility

class MapLogicTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    private fun loc(uid: String, agoMin: Long) = FriendLocationEntity(
        uid = uid,
        displayName = uid,
        lat = 36.8,
        lng = 10.18,
        updatedAt = now - agoMin * minute,
    )

    private fun event(id: String, lat: Double, lng: Double) = EventEntity(
        id = id,
        type = EventType.CAR_MEET,
        title = id,
        description = "",
        organizerId = "org",
        organizerName = "Org",
        visibility = Visibility.PUBLIC,
        startAt = now + 60 * minute,
        meetingLat = lat,
        meetingLng = lng,
        meetingLabel = "",
        capacity = 10,
        updatedAt = now,
    )

    @Test
    fun staleAfterThirtyMinutes() {
        assertFalse(MapLogic.isStale(now - 30 * minute, now))
        assertTrue(MapLogic.isStale(now - 31 * minute, now))
    }

    @Test
    fun pinsExcludeMeAndMarkFriends() {
        val pins = MapLogic.pins(
            locations = listOf(loc("me", 1), loc("ali", 2), loc("sami", 5)),
            friendUids = setOf("ali"),
            myUid = "me",
            nowMs = now,
        )
        assertEquals(listOf("ali", "sami"), pins.map { it.location.uid })
        assertTrue(pins.first { it.location.uid == "ali" }.isFriend)
        assertFalse(pins.first { it.location.uid == "sami" }.isFriend)
    }

    @Test
    fun pinsPutFreshBeforeStaleThenMostRecentFirst() {
        val pins = MapLogic.pins(
            locations = listOf(loc("old", 120), loc("b", 10), loc("a", 1)),
            friendUids = emptySet(),
            myUid = null,
            nowMs = now,
        )
        assertEquals(listOf("a", "b", "old"), pins.map { it.location.uid })
        assertTrue(pins.last().stale)
    }

    @Test
    fun nearbyEventsRespectRadius() {
        val tunis = LatLng(36.8065, 10.1815)
        val events = listOf(
            event("near", 36.85, 10.2), // about 5 km
            event("far", 35.8256, 10.6084), // Sousse, about 115 km
        )
        val within50 = MapLogic.nearbyEvents(events, tunis, 50, "me", emptySet(), false, now)
        assertEquals(listOf("near"), within50.map { it.event.id })
        val within200 = MapLogic.nearbyEvents(events, tunis, 200, "me", emptySet(), false, now)
        assertEquals(setOf("near", "far"), within200.map { it.event.id }.toSet())
    }

    @Test
    fun nearbyEventsShowAllWhenPositionUnknown() {
        val events = listOf(event("a", 36.85, 10.2), event("b", 35.8, 10.6))
        assertEquals(2, MapLogic.nearbyEvents(events, null, 5, "me", emptySet(), false, now).size)
    }

    @Test
    fun clampRadiusSnapsToRangeAndStep() {
        assertEquals(5, MapLogic.clampRadius(0))
        assertEquals(200, MapLogic.clampRadius(500))
        assertEquals(50, MapLogic.clampRadius(52))
    }

    @Test
    fun speedHiddenWhenParked() {
        assertNull(MapLogic.displaySpeed(null))
        assertNull(MapLogic.displaySpeed(1.2))
        assertEquals(72, MapLogic.displaySpeed(71.6))
    }

    @Test
    fun monogramIsFirstLetterUppercase() {
        assertEquals("S", MapLogic.monogram("  sami"))
        assertEquals("?", MapLogic.monogram(""))
    }
}
