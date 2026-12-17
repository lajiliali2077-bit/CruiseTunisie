package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.data.remote.RouteResult

/** State of the creation wizard (SPEC §5.3), filled step by step and kept by the ViewModel. */
data class EventDraft(
    var type: EventType? = null,
    var title: String = "",
    var description: String = "",
    var startAt: Long? = null,
    /** Meeting point (kind MEET). */
    var meeting: Waypoint? = null,
    /** Intermediate stops of a SORTIE, in order (REPOS / PHOTO / MEET). */
    var waypoints: MutableList<Waypoint> = mutableListOf(),
    var destination: Waypoint? = null,
    var visibility: Visibility = Visibility.PUBLIC,
    var groupIds: MutableSet<String> = mutableSetOf(),
    var capacity: Int = 20,
    var route: RouteResult? = null,
)

/** Every reason the wizard can refuse to go on. The UI maps each one to a French string. */
enum class EventError {
    TYPE_REQUIRED,
    TITLE_REQUIRED,
    TITLE_TOO_LONG,
    DESCRIPTION_TOO_LONG,
    DATE_REQUIRED,
    DATE_IN_PAST,
    MEETING_REQUIRED,
    DESTINATION_REQUIRED,
    CAR_MEET_HAS_ROUTE,
    GROUPS_REQUIRED,
    CAPACITY_RANGE,
}

/**
 * Blocking validation of the event wizard (pure Kotlin, tested on the JVM).
 * Business rule mirrored by firestore.rules: a CAR_MEET is a single point (no stops, no destination,
 * no route); a SORTIE must have a destination.
 */
object EventValidator {

    const val TITLE_MAX = 60
    const val DESCRIPTION_MAX = 500
    const val CAPACITY_MIN = 2
    const val CAPACITY_MAX = 200

    /** Default duration used for endAt (a car meet or a sortie without a computed route). */
    private const val DEFAULT_DURATION_MS = 3L * 60 * 60 * 1000

    enum class Step { TYPE, DETAILS, DATE, PLACES, VISIBILITY, CAPACITY }

    fun validateStep(step: Step, d: EventDraft, nowMs: Long): List<EventError> {
        val errors = mutableListOf<EventError>()
        when (step) {
            Step.TYPE -> if (d.type == null) errors += EventError.TYPE_REQUIRED
            Step.DETAILS -> {
                val title = d.title.trim()
                if (title.isEmpty()) errors += EventError.TITLE_REQUIRED
                if (title.length > TITLE_MAX) errors += EventError.TITLE_TOO_LONG
                if (d.description.trim().length > DESCRIPTION_MAX) errors += EventError.DESCRIPTION_TOO_LONG
            }
            Step.DATE -> {
                val start = d.startAt
                if (start == null) errors += EventError.DATE_REQUIRED
                else if (start <= nowMs) errors += EventError.DATE_IN_PAST
            }
            Step.PLACES -> {
                if (d.meeting == null) errors += EventError.MEETING_REQUIRED
                when (d.type) {
                    EventType.SORTIE -> if (d.destination == null) errors += EventError.DESTINATION_REQUIRED
                    EventType.CAR_MEET ->
                        if (d.waypoints.isNotEmpty() || d.destination != null || d.route != null) {
                            errors += EventError.CAR_MEET_HAS_ROUTE
                        }
                    null -> errors += EventError.TYPE_REQUIRED
                }
            }
            Step.VISIBILITY ->
                if (d.visibility == Visibility.GROUPS && d.groupIds.isEmpty()) errors += EventError.GROUPS_REQUIRED
            Step.CAPACITY ->
                if (d.capacity !in CAPACITY_MIN..CAPACITY_MAX) errors += EventError.CAPACITY_RANGE
        }
        return errors
    }

    fun validateAll(d: EventDraft, nowMs: Long): List<EventError> =
        Step.entries.flatMap { validateStep(it, d, nowMs) }.distinct()

    /**
     * Builds the entity to save. The caller validated the draft first ([validateAll] empty).
     * A CAR_MEET always gets empty waypoints and null destination/route, whatever the draft holds.
     * The organizer is the first participant.
     */
    fun toEntity(
        d: EventDraft,
        id: String,
        organizerId: String,
        organizerName: String,
        organizerPhone: String?,
        nowMs: Long,
    ): EventEntity {
        val type = requireNotNull(d.type) { "type required" }
        val meeting = requireNotNull(d.meeting) { "meeting point required" }
        val start = requireNotNull(d.startAt) { "date required" }
        val isMeet = type == EventType.CAR_MEET
        val dest = if (isMeet) null else d.destination
        val route = if (isMeet) null else d.route
        val durationMs = route?.durationMin?.let { it * 60_000L } ?: DEFAULT_DURATION_MS
        return EventEntity(
            id = id,
            type = type,
            title = d.title.trim(),
            description = d.description.trim(),
            organizerId = organizerId,
            organizerName = organizerName,
            organizerPhone = organizerPhone?.trim()?.takeIf { it.isNotEmpty() },
            visibility = d.visibility,
            groupIds = if (d.visibility == Visibility.GROUPS) d.groupIds.sorted() else emptyList(),
            startAt = start,
            endAt = start + durationMs,
            meetingLat = meeting.lat,
            meetingLng = meeting.lng,
            meetingLabel = meeting.label.trim(),
            waypoints = if (isMeet) emptyList() else d.waypoints.toList(),
            destLat = dest?.lat,
            destLng = dest?.lng,
            destLabel = dest?.label?.trim(),
            routePolyline = route?.polyline,
            distanceKm = route?.distanceKm,
            durationMin = route?.durationMin,
            capacity = d.capacity.coerceIn(CAPACITY_MIN, CAPACITY_MAX),
            participantIds = listOf(organizerId),
            status = EventStatus.PLANNED,
            hidden = false,
            updatedAt = nowMs,
        )
    }

    /** Ordered points of the route: meeting point, stops, destination (input of OsrmApi.route). */
    fun routePoints(d: EventDraft): List<LatLng> = buildList {
        d.meeting?.let { add(LatLng(it.lat, it.lng)) }
        if (d.type != EventType.CAR_MEET) {
            d.waypoints.forEach { add(LatLng(it.lat, it.lng)) }
            d.destination?.let { add(LatLng(it.lat, it.lng)) }
        }
    }

    /** Convenience for the map step: a meeting waypoint at the long-pressed point. */
    fun meetingAt(lat: Double, lng: Double, label: String): Waypoint = Waypoint(lat, lng, label, WaypointKind.MEET)
}
