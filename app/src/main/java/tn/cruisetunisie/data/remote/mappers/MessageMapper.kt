package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.MessageEntity

/** groups/{gid}/messages/{mid}: senderId, senderName, text?, audioUrl?, imageUrl?, createdAt (+ updatedAt). */
fun MessageEntity.toMap(): Map<String, Any?> = mapOf(
    "senderId" to senderId,
    "senderName" to senderName,
    "text" to text,
    "audioUrl" to audioUrl,
    "imageUrl" to imageUrl,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
)

fun messageFromMap(groupId: String, id: String, map: Map<String, Any?>): MessageEntity {
    val createdAt = MapReads.longOr(map, "createdAt")
    return MessageEntity(
        id = id,
        groupId = groupId,
        senderId = MapReads.stringOr(map, "senderId"),
        senderName = MapReads.stringOr(map, "senderName"),
        text = MapReads.string(map, "text"),
        audioUrl = MapReads.string(map, "audioUrl"),
        imageUrl = MapReads.string(map, "imageUrl"),
        createdAt = createdAt,
        updatedAt = MapReads.long(map, "updatedAt") ?: createdAt,
    )
}

/** The parent group id is read from the path groups/{gid}/messages/{mid}. */
fun DocumentSnapshot.toMessageEntity(): MessageEntity? {
    val gid = reference.parent.parent?.id ?: return null
    return data?.let { messageFromMap(gid, id, it) }
}
