package tn.cruisetunisie.data.local

import androidx.room.TypeConverter
import org.json.JSONArray
import org.json.JSONObject
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.local.entities.MediaType
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind

/**
 * Room TypeConverters: lists are stored as JSON text (org.json, bundled with Android),
 * enums by their name (stable even if the declaration order changes).
 */
class Converters {

    // ---- List<String> ----
    @TypeConverter
    fun fromStringList(value: List<String>?): String {
        val array = JSONArray()
        value?.forEach { array.put(it) }
        return array.toString()
    }

    @TypeConverter
    fun toStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        val array = JSONArray(value)
        return List(array.length()) { i -> array.getString(i) }
    }

    // ---- List<Waypoint> ----
    @TypeConverter
    fun fromWaypoints(value: List<Waypoint>?): String {
        val array = JSONArray()
        value?.forEach { wp ->
            array.put(
                JSONObject()
                    .put("lat", wp.lat)
                    .put("lng", wp.lng)
                    .put("label", wp.label)
                    .put("kind", wp.kind.name),
            )
        }
        return array.toString()
    }

    @TypeConverter
    fun toWaypoints(value: String?): List<Waypoint> {
        if (value.isNullOrBlank()) return emptyList()
        val array = JSONArray(value)
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            Waypoint(
                lat = o.getDouble("lat"),
                lng = o.getDouble("lng"),
                label = o.optString("label", ""),
                kind = enumOrDefault(o.optString("kind"), WaypointKind.REPOS),
            )
        }
    }

    // ---- Enums (by name) ----
    @TypeConverter fun fromRole(v: Role): String = v.name
    @TypeConverter fun toRole(v: String): Role = enumOrDefault(v, Role.MEMBER)

    @TypeConverter fun fromGroupRole(v: GroupRole): String = v.name
    @TypeConverter fun toGroupRole(v: String): GroupRole = enumOrDefault(v, GroupRole.MEMBER)

    @TypeConverter fun fromFriendStatus(v: FriendStatus): String = v.name
    @TypeConverter fun toFriendStatus(v: String): FriendStatus = enumOrDefault(v, FriendStatus.PENDING)

    @TypeConverter fun fromEventType(v: EventType): String = v.name
    @TypeConverter fun toEventType(v: String): EventType = enumOrDefault(v, EventType.SORTIE)

    @TypeConverter fun fromVisibility(v: Visibility): String = v.name
    @TypeConverter fun toVisibility(v: String): Visibility = enumOrDefault(v, Visibility.PUBLIC)

    @TypeConverter fun fromEventStatus(v: EventStatus): String = v.name
    @TypeConverter fun toEventStatus(v: String): EventStatus = enumOrDefault(v, EventStatus.PLANNED)

    @TypeConverter fun fromWaypointKind(v: WaypointKind): String = v.name
    @TypeConverter fun toWaypointKind(v: String): WaypointKind = enumOrDefault(v, WaypointKind.REPOS)

    @TypeConverter fun fromMediaType(v: MediaType?): String? = v?.name
    @TypeConverter fun toMediaType(v: String?): MediaType? =
        v?.let { name -> MediaType.entries.firstOrNull { it.name == name } }

    @TypeConverter fun fromOpType(v: OpType): String = v.name
    @TypeConverter fun toOpType(v: String): OpType = enumOrDefault(v, OpType.UPDATE)

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
