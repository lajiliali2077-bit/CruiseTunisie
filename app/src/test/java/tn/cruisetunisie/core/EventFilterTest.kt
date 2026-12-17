package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Visibility
import java.time.LocalDateTime
import java.time.ZoneId

class EventFilterTest {

    private val zone = ZoneId.of("Africa/Tunis")

    /** Thursday 17 Dec 2026, 10:00 in Tunis. */
    private val now = LocalDateTime.of(2026, 12, 17, 10, 0).atZone(zone).toInstant().toEpochMilli()
    private val hour = 3_600_000L
    private val day = 24 * hour

    private val tunis = LatLng(36.8065, 10.1815)
    private val sousse = LatLng(35.8256, 10.6360)
    private val bizerte = LatLng(37.2744, 9.8739)

    private fun event(
        id: String,
        startAt: Long = now + day,
        type: EventType = EventType.CAR_MEET,
        at: LatLng = tunis,
        title: String = "Event $id",
        meetingLabel: String = "Lac",
        destLabel: String? = null,
        visibility: Visibility = Visibility.PUBLIC,
        groupIds: List<String> = emptyList(),
        participants: Int = 1,
        capacity: Int = 20,
        status: EventStatus = EventStatus.PLANNED,
        hidden: Boolean = false,
    ) = EventEntity(
        id = id,
        type = type,
        title = title,
        description = "",
        organizerId = "org",
        organizerName = "Org",
        visibility = visibility,
        groupIds = groupIds,
        startAt = startAt,
        meetingLat = at.lat,
        meetingLng = at.lng,
        meetingLabel = meetingLabel,
        destLabel = destLabel,
        capacity = capacity,
        participantIds = List(participants) { "p$it" },
        status = status,
        hidden = hidden,
        updatedAt = 0L,
    )

    private fun run(
        events: List<EventEntity>,
        query: EventQuery = EventQuery(),
        me: LatLng? = null,
        myUid: String? = "p0",
        groups: Set<String> = emptySet(),
        admin: Boolean = false,
    ) = EventFilter.apply(events, query, me, myUid, groups, admin, now, zone)

    private fun ids(items: List<EventListItem>) = items.map { it.event.id }

    @Test fun excludesHiddenCancelledDoneAndPast() {
        val list = listOf(
            event("ok"),
            event("hidden", hidden = true),
            event("cancelled", status = EventStatus.CANCELLED),
            event("done", status = EventStatus.DONE),
            event("past", startAt = now - 7 * hour),
            event("recent", startAt = now - 5 * hour),
            event("ongoing", startAt = now - 2 * day, status = EventStatus.ONGOING),
        )
        assertEquals(setOf("ok", "recent", "ongoing"), ids(run(list)).toSet())
    }

    @Test fun adminSeesHidden() {
        assertEquals(listOf("hidden"), ids(run(listOf(event("hidden", hidden = true)), admin = true)))
    }

    @Test fun textSearchIgnoresAccentsAndCase() {
        val list = listOf(
            event("a", title = "Sortie Sidi Bou Saïd"),
            event("b", meetingLabel = "Parking Carrefour La Marsa"),
            event("c", type = EventType.SORTIE, destLabel = "Kélibia"),
            event("d", title = "Autre"),
        )
        assertEquals(listOf("a"), ids(run(list, EventQuery(text = "  sidi bou SAID "))))
        assertEquals(listOf("b"), ids(run(list, EventQuery(text = "marsa"))))
        assertEquals(listOf("c"), ids(run(list, EventQuery(text = "kelibia"))))
    }

    @Test fun typeFilter() {
        val list = listOf(event("meet"), event("sortie", type = EventType.SORTIE))
        assertEquals(listOf("sortie"), ids(run(list, EventQuery(types = setOf(EventType.SORTIE)))))
        assertTrue(run(list, EventQuery(types = emptySet())).isEmpty())
    }

    @Test fun visibilityFilter() {
        val list = listOf(
            event("pub", startAt = now + hour),
            event("mine", startAt = now + 2 * hour, visibility = Visibility.GROUPS, groupIds = listOf("g1")),
            event("other", startAt = now + 3 * hour, visibility = Visibility.GROUPS, groupIds = listOf("g9")),
        )
        val groups = setOf("g1")
        assertEquals(listOf("pub"), ids(run(list, EventQuery(visibility = VisibilityFilter.PUBLIC), groups = groups)))
        assertEquals(listOf("mine"), ids(run(list, EventQuery(visibility = VisibilityFilter.MY_GROUPS), groups = groups)))
        assertEquals(3, run(list, groups = groups).size)
    }

    @Test fun periodFilter() {
        val list = listOf(
            event("today", startAt = now + 5 * hour),
            event("tomorrow", startAt = now + day),
            event("in6days", startAt = now + 6 * day),
            event("in10days", startAt = now + 10 * day),
            event("in40days", startAt = now + 40 * day),
        )
        assertEquals(listOf("today"), ids(run(list, EventQuery(period = EventPeriod.TODAY))))
        assertEquals(listOf("today", "tomorrow", "in6days"), ids(run(list, EventQuery(period = EventPeriod.WEEK))))
        assertEquals(4, run(list, EventQuery(period = EventPeriod.MONTH)).size)
        assertEquals(5, run(list, EventQuery(period = EventPeriod.ALL)).size)
    }

    @Test fun radiusFilterIgnoredWithoutPosition() {
        val list = listOf(event("tunis", at = tunis), event("sousse", at = sousse))
        assertEquals(listOf("tunis"), ids(run(list, EventQuery(radiusKm = 50), me = tunis)))
        assertEquals(2, run(list, EventQuery(radiusKm = 50), me = null).size)
    }

    @Test fun sortByDate() {
        val list = listOf(event("late", startAt = now + 3 * day), event("soon", startAt = now + hour))
        assertEquals(listOf("soon", "late"), ids(run(list)))
    }

    @Test fun sortByDistanceUnknownLast() {
        val list = listOf(event("sousse", at = sousse), event("bizerte", at = bizerte), event("tunis", at = tunis))
        assertEquals(
            listOf("tunis", "bizerte", "sousse"),
            ids(run(list, EventQuery(sort = EventSort.DISTANCE), me = tunis)),
        )
        val withoutPosition = EventFilter.sort(
            listOf(
                EventFilter.toItem(event("unknown", startAt = now + hour), null, null),
                EventFilter.toItem(event("known"), tunis, null),
            ),
            EventSort.DISTANCE,
        )
        assertEquals(listOf("known", "unknown"), ids(withoutPosition))
    }

    @Test fun sortByPopularityThenDate() {
        val list = listOf(
            event("small", participants = 2),
            event("bigLate", startAt = now + 2 * day, participants = 10),
            event("bigSoon", startAt = now + hour, participants = 10),
        )
        assertEquals(listOf("bigSoon", "bigLate", "small"), ids(run(list, EventQuery(sort = EventSort.POPULARITY))))
    }

    @Test fun itemValues() {
        val full = EventFilter.toItem(event("f", participants = 20, capacity = 20), tunis, "p3")
        assertTrue(full.isFull)
        assertTrue(full.joined)
        assertEquals(1f, full.fillRatio, 1e-6f)
        assertEquals(0.0, full.distanceKm!!, 1e-6)

        val half = EventFilter.toItem(event("h", participants = 5, capacity = 10), null, "x")
        assertFalse(half.isFull)
        assertFalse(half.joined)
        assertEquals(0.5f, half.fillRatio, 1e-6f)
        assertNull(half.distanceKm)
    }
}
