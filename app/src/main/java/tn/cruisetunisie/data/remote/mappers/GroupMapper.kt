package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole

/** groups/{gid}: name, description, coverUrl, ownerId, isPublic, inviteCode, memberIds[], memberCount, updatedAt. */
fun GroupEntity.toMap(): Map<String, Any?> = mapOf(
    "name" to name,
    "description" to description,
    "coverUrl" to coverUrl,
    "ownerId" to ownerId,
    "isPublic" to isPublic,
    "inviteCode" to inviteCode,
    "memberIds" to memberIds,
    "memberCount" to memberCount.toLong(),
    "updatedAt" to updatedAt,
)

fun groupFromMap(id: String, map: Map<String, Any?>): GroupEntity {
    val memberIds = MapReads.stringList(map, "memberIds")
    return GroupEntity(
        id = id,
        name = MapReads.stringOr(map, "name"),
        description = MapReads.stringOr(map, "description"),
        coverUrl = MapReads.string(map, "coverUrl"),
        ownerId = MapReads.stringOr(map, "ownerId"),
        isPublic = MapReads.bool(map, "isPublic", default = true),
        inviteCode = MapReads.stringOr(map, "inviteCode"),
        memberIds = memberIds,
        memberCount = MapReads.int(map, "memberCount") ?: memberIds.size,
        updatedAt = MapReads.longOr(map, "updatedAt"),
    )
}

fun DocumentSnapshot.toGroupEntity(): GroupEntity? = data?.let { groupFromMap(id, it) }

/** groups/{gid}/members/{uid}: role, joinedAt (+ displayName and updatedAt for the member list). */
fun GroupMemberEntity.toMap(): Map<String, Any?> = mapOf(
    "role" to role.name,
    "displayName" to displayName,
    "joinedAt" to joinedAt,
    "updatedAt" to updatedAt,
)

fun groupMemberFromMap(groupId: String, uid: String, map: Map<String, Any?>): GroupMemberEntity {
    val joinedAt = MapReads.longOr(map, "joinedAt")
    return GroupMemberEntity(
        groupId = groupId,
        uid = uid,
        role = MapReads.enumOr(map, "role", GroupRole.MEMBER),
        displayName = MapReads.stringOr(map, "displayName"),
        joinedAt = joinedAt,
        updatedAt = MapReads.long(map, "updatedAt") ?: joinedAt,
    )
}

/** The parent group id is read from the path groups/{gid}/members/{uid}. */
fun DocumentSnapshot.toGroupMemberEntity(): GroupMemberEntity? {
    val gid = reference.parent.parent?.id ?: return null
    return data?.let { groupMemberFromMap(gid, id, it) }
}
