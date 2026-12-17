package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A SORTIE (route with waypoints and destination) or a CAR_MEET (meeting point only:
 * waypoints empty, dest and route null). The meeting point is flattened into 3 columns.
 */
@Entity(tableName = "events", indices = [Index("startAt")])
data class EventEntity(
    @PrimaryKey val id: String,
    val type: EventType,
    val title: String,
    val description: String,
    val organizerId: String,
    val organizerName: String,
    val organizerPhone: String? = null,
    val visibility: Visibility,
    val groupIds: List<String> = emptyList(),
    val startAt: Long,
    val endAt: Long? = null,
    val meetingLat: Double,
    val meetingLng: Double,
    val meetingLabel: String,
    val waypoints: List<Waypoint> = emptyList(),
    val destLat: Double? = null,
    val destLng: Double? = null,
    val destLabel: String? = null,
    val routePolyline: String? = null,
    val distanceKm: Double? = null,
    val durationMin: Int? = null,
    val capacity: Int,
    val participantIds: List<String> = emptyList(),
    val status: EventStatus = EventStatus.PLANNED,
    val hidden: Boolean = false,
    val updatedAt: Long,
)
