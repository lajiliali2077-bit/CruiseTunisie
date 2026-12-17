package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.FriendLocationEntity

/**
 * locations/{uid}: lat, lng, speedKmh?, updatedAt, audience[] (+ displayName/avatarUrl so the map needs no extra
 * user read). [audience] null = key omitted, so a merge write keeps the audience already stored.
 */
fun FriendLocationEntity.toMap(audience: List<String>? = null): Map<String, Any?> = buildMap<String, Any?> {
    put("lat", lat)
    put("lng", lng)
    put("speedKmh", speedKmh)
    put("displayName", displayName)
    put("avatarUrl", avatarUrl)
    put("updatedAt", updatedAt)
    if (audience != null) put("audience", audience.distinct())
}

fun locationFromMap(uid: String, map: Map<String, Any?>): FriendLocationEntity? {
    val lat = MapReads.double(map, "lat") ?: return null
    val lng = MapReads.double(map, "lng") ?: return null
    return FriendLocationEntity(
        uid = uid,
        displayName = MapReads.stringOr(map, "displayName"),
        avatarUrl = MapReads.string(map, "avatarUrl"),
        lat = lat,
        lng = lng,
        speedKmh = MapReads.double(map, "speedKmh"),
        updatedAt = MapReads.longOr(map, "updatedAt"),
    )
}

fun DocumentSnapshot.toFriendLocationEntity(): FriendLocationEntity? = data?.let { locationFromMap(id, it) }

/** The audience list of a location document (not part of the Room entity). */
fun DocumentSnapshot.audience(): List<String> = data?.let { MapReads.stringList(it, "audience") } ?: emptyList()
