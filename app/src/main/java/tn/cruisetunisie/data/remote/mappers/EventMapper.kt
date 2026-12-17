package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind

/**
 * events/{eid} (SPEC §4). Nullable fields are written explicitly as null (never omitted) so the security rules
 * can check "destination == null" / "routePolyline == null" for a CAR_MEET.
 */
fun EventEntity.toMap(): Map<String, Any?> {
    val isMeet = type == EventType.CAR_MEET
    val destination: Map<String, Any?>? =
        if (!isMeet && destLat != null && destLng != null) {
            mapOf("lat" to destLat, "lng" to destLng, "label" to (destLabel ?: ""))
        } else {
            null
        }
    return mapOf(
        "type" to type.name,
        "title" to title,
        "description" to description,
        "organizerId" to organizerId,
        "organizerName" to organizerName,
        "organizerPhone" to organizerPhone,
        "visibility" to visibility.name,
        "groupIds" to groupIds,
        "startAt" to startAt,
        "endAt" to endAt,
        "meetingPoint" to mapOf("lat" to meetingLat, "lng" to meetingLng, "label" to meetingLabel),
        "waypoints" to if (isMeet) emptyList() else waypoints.map { it.toMap() },
        "destination" to destination,
        "routePolyline" to if (isMeet) null else routePolyline,
        "distanceKm" to if (isMeet) null else distanceKm,
        "durationMin" to if (isMeet) null else durationMin?.toLong(),
        "capacity" to capacity.toLong(),
        "participantIds" to participantIds,
        "status" to status.name,
        "hidden" to hidden,
        "updatedAt" to updatedAt,
    )
}

fun Waypoint.toMap(): Map<String, Any?> = mapOf("lat" to lat, "lng" to lng, "label" to label, "kind" to kind.name)

fun eventFromMap(id: String, map: Map<String, Any?>): EventEntity {
    val type = MapReads.enumOr(map, "type", EventType.CAR_MEET)
    val isMeet = type == EventType.CAR_MEET
    val meeting = MapReads.subMap(map, "meetingPoint") ?: emptyMap()
    val dest = if (isMeet) null else MapReads.subMap(map, "destination")
    val waypoints = if (isMeet) {
        emptyList()
    } else {
        MapReads.mapList(map, "waypoints").mapNotNull { wp ->
            val lat = MapReads.double(wp, "lat") ?: return@mapNotNull null
            val lng = MapReads.double(wp, "lng") ?: return@mapNotNull null
            Waypoint(lat, lng, MapReads.stringOr(wp, "label"), MapReads.enumOr(wp, "kind", WaypointKind.REPOS))
        }
    }
    return EventEntity(
        id = id,
        type = type,
        title = MapReads.stringOr(map, "title"),
        description = MapReads.stringOr(map, "description"),
        organizerId = MapReads.stringOr(map, "organizerId"),
        organizerName = MapReads.stringOr(map, "organizerName"),
        organizerPhone = MapReads.string(map, "organizerPhone"),
        visibility = MapReads.enumOr(map, "visibility", Visibility.PUBLIC),
        groupIds = MapReads.stringList(map, "groupIds"),
        startAt = MapReads.longOr(map, "startAt"),
        endAt = MapReads.long(map, "endAt"),
        meetingLat = MapReads.double(meeting, "lat") ?: 0.0,
        meetingLng = MapReads.double(meeting, "lng") ?: 0.0,
        meetingLabel = MapReads.stringOr(meeting, "label"),
        waypoints = waypoints,
        destLat = dest?.let { MapReads.double(it, "lat") },
        destLng = dest?.let { MapReads.double(it, "lng") },
        destLabel = dest?.let { MapReads.string(it, "label") },
        routePolyline = if (isMeet) null else MapReads.string(map, "routePolyline"),
        distanceKm = if (isMeet) null else MapReads.double(map, "distanceKm"),
        durationMin = if (isMeet) null else MapReads.int(map, "durationMin"),
        capacity = MapReads.int(map, "capacity") ?: 0,
        participantIds = MapReads.stringList(map, "participantIds"),
        status = MapReads.enumOr(map, "status", EventStatus.PLANNED),
        hidden = MapReads.bool(map, "hidden"),
        updatedAt = MapReads.longOr(map, "updatedAt"),
    )
}

fun DocumentSnapshot.toEventEntity(): EventEntity? = data?.let { eventFromMap(id, it) }
