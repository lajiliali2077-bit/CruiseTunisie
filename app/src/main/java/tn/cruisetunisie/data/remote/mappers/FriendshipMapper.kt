package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.FriendshipEntity

/** friendships/{a_b} (sorted uids): users[2], requesterId, status, updatedAt. */
fun FriendshipEntity.toMap(): Map<String, Any?> = mapOf(
    "users" to listOf(userA, userB).sorted(),
    "requesterId" to requesterId,
    "status" to status.name,
    "updatedAt" to updatedAt,
)

fun friendshipFromMap(id: String, map: Map<String, Any?>): FriendshipEntity? {
    val users = MapReads.stringList(map, "users").sorted()
    if (users.size != 2) return null
    return FriendshipEntity(
        id = id,
        userA = users[0],
        userB = users[1],
        requesterId = MapReads.stringOr(map, "requesterId"),
        status = MapReads.enumOr(map, "status", FriendStatus.PENDING),
        updatedAt = MapReads.longOr(map, "updatedAt"),
    )
}

fun DocumentSnapshot.toFriendshipEntity(): FriendshipEntity? = data?.let { friendshipFromMap(id, it) }
