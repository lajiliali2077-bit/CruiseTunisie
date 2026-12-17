package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Visibility
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class EventSort { DATE, DISTANCE, POPULARITY }

enum class EventPeriod { ALL, TODAY, WEEK, MONTH }

enum class VisibilityFilter { ALL, PUBLIC, MY_GROUPS }

/** Everything the Home screen lets the user choose (search, filters, sort). */
data class EventQuery(
    val text: String = "",
    val types: Set<EventType> = EventType.entries.toSet(),
    val visibility: VisibilityFilter = VisibilityFilter.ALL,
    val period: EventPeriod = EventPeriod.ALL,
    val radiusKm: Int? = null,
    val sort: EventSort = EventSort.DATE,
)

/** One card of the Home list, with the values computed once for display. */
data class EventListItem(
    val event: EventEntity,
    /** Distance from me to the meeting point, null when my position is unknown. */
    val distanceKm: Double?,
    /** participants / capacity, between 0 and 1 (for the ProgressBar). */
    val fillRatio: Float,
    val isFull: Boolean,
    val joined: Boolean,
)

/** Search, filters and sort of the event list (SPEC §5.3), pure Kotlin and tested on the JVM. */
object EventFilter {

    /** An event whose start is older than this is considered over (unless it is ONGOING). */
    const val PAST_GRACE_MS = 6L * 60 * 60 * 1000

    private val DIACRITICS = "\\p{Mn}+".toRegex()

    fun apply(
        events: List<EventEntity>,
        query: EventQuery,
        me: LatLng?,
        myUid: String?,
        myGroupIds: Set<String>,
        isAdmin: Boolean,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<EventListItem> {
        val needle = normalize(query.text.trim())
        val periodEnd = periodEnd(query.period, nowMs, zone)
        val items = events.asSequence()
            .filter { isAdmin || !it.hidden }
            .filter { it.status != EventStatus.CANCELLED && it.status != EventStatus.DONE }
            .filter { it.status == EventStatus.ONGOING || it.startAt >= nowMs - PAST_GRACE_MS }
            .filter { it.type in query.types }
            .filter { matchesVisibility(it, query.visibility, myGroupIds) }
            .filter { periodEnd == null || it.startAt < periodEnd }
            .filter { needle.isEmpty() || matchesText(it, needle) }
            .map { toItem(it, me, myUid) }
            .filter { item ->
                val radius = query.radiusKm
                radius == null || me == null || (item.distanceKm != null && item.distanceKm <= radius)
            }
            .toList()
        return sort(items, query.sort)
    }

    fun sort(items: List<EventListItem>, sort: EventSort): List<EventListItem> = when (sort) {
        EventSort.DATE -> items.sortedWith(compareBy<EventListItem> { it.event.startAt }.thenBy { it.event.id })
        EventSort.DISTANCE -> items.sortedWith(
            compareBy<EventListItem> { it.distanceKm == null }
                .thenBy { it.distanceKm ?: 0.0 }
                .thenBy { it.event.startAt },
        )
        EventSort.POPULARITY -> items.sortedWith(
            compareByDescending<EventListItem> { it.event.participantIds.size }.thenBy { it.event.startAt },
        )
    }

    fun toItem(event: EventEntity, me: LatLng?, myUid: String?): EventListItem {
        val count = event.participantIds.size
        val ratio = if (event.capacity > 0) (count.toFloat() / event.capacity).coerceIn(0f, 1f) else 1f
        return EventListItem(
            event = event,
            distanceKm = me?.let { GeoUtils.distanceKm(it, LatLng(event.meetingLat, event.meetingLng)) },
            fillRatio = ratio,
            isFull = count >= event.capacity,
            joined = myUid != null && myUid in event.participantIds,
        )
    }

    /** Exclusive upper bound of the period: end of today, today + 7 days, today + 1 month; null for ALL. */
    fun periodEnd(period: EventPeriod, nowMs: Long, zone: ZoneId): Long? {
        if (period == EventPeriod.ALL) return null
        val startOfToday = Instant.ofEpochMilli(nowMs).atZone(zone).truncatedTo(ChronoUnit.DAYS)
        val end = when (period) {
            EventPeriod.TODAY -> startOfToday.plusDays(1)
            EventPeriod.WEEK -> startOfToday.plusDays(7)
            EventPeriod.MONTH -> startOfToday.plusMonths(1)
            EventPeriod.ALL -> return null
        }
        return end.toInstant().toEpochMilli()
    }

    private fun matchesVisibility(e: EventEntity, filter: VisibilityFilter, myGroupIds: Set<String>): Boolean =
        when (filter) {
            VisibilityFilter.ALL -> true
            VisibilityFilter.PUBLIC -> e.visibility == Visibility.PUBLIC
            VisibilityFilter.MY_GROUPS -> e.visibility == Visibility.GROUPS && e.groupIds.any { it in myGroupIds }
        }

    private fun matchesText(e: EventEntity, needle: String): Boolean =
        listOf(e.title, e.description, e.meetingLabel, e.destLabel.orEmpty())
            .any { normalize(it).contains(needle) }

    /** Lower case without accents: « Sidi Bou Saïd » matches « sidi bou said ». */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase(Locale.ROOT)
}
