package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.MediaType
import tn.cruisetunisie.data.local.entities.PostEntity

/** posts/{pid}. likedByMe is local only (derived from posts/{pid}/likes/{myUid}) and is never written. */
fun PostEntity.toMap(): Map<String, Any?> = mapOf(
    "authorId" to authorId,
    "authorName" to authorName,
    "text" to text,
    "mediaUrl" to mediaUrl,
    "mediaType" to mediaType?.name,
    "tags" to tags,
    "likeCount" to likeCount.toLong(),
    "commentCount" to commentCount.toLong(),
    "pinned" to pinned,
    "hidden" to hidden,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
)

/** [likedByMe] comes from the local cache (or the likes subcollection), not from the post document. */
fun postFromMap(id: String, map: Map<String, Any?>, likedByMe: Boolean = false): PostEntity {
    val createdAt = MapReads.longOr(map, "createdAt")
    return PostEntity(
        id = id,
        authorId = MapReads.stringOr(map, "authorId"),
        authorName = MapReads.stringOr(map, "authorName"),
        text = MapReads.stringOr(map, "text"),
        mediaUrl = MapReads.string(map, "mediaUrl"),
        mediaType = MapReads.enumOrNull<MediaType>(map, "mediaType"),
        tags = MapReads.stringList(map, "tags"),
        likeCount = (MapReads.int(map, "likeCount") ?: 0).coerceAtLeast(0),
        commentCount = (MapReads.int(map, "commentCount") ?: 0).coerceAtLeast(0),
        likedByMe = likedByMe,
        pinned = MapReads.bool(map, "pinned"),
        hidden = MapReads.bool(map, "hidden"),
        createdAt = createdAt,
        updatedAt = MapReads.long(map, "updatedAt") ?: createdAt,
    )
}

fun DocumentSnapshot.toPostEntity(likedByMe: Boolean = false): PostEntity? =
    data?.let { postFromMap(id, it, likedByMe) }

/** posts/{pid}/comments/{cid}: authorId, authorName, text, createdAt, updatedAt. */
fun CommentEntity.toMap(): Map<String, Any?> = mapOf(
    "authorId" to authorId,
    "authorName" to authorName,
    "text" to text,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
)

fun commentFromMap(postId: String, id: String, map: Map<String, Any?>): CommentEntity {
    val createdAt = MapReads.longOr(map, "createdAt")
    return CommentEntity(
        id = id,
        postId = postId,
        authorId = MapReads.stringOr(map, "authorId"),
        authorName = MapReads.stringOr(map, "authorName"),
        text = MapReads.stringOr(map, "text"),
        createdAt = createdAt,
        updatedAt = MapReads.long(map, "updatedAt") ?: createdAt,
    )
}

/** The parent post id is read from the path posts/{pid}/comments/{cid}. */
fun DocumentSnapshot.toCommentEntity(): CommentEntity? {
    val postId = reference.parent.parent?.id ?: return null
    return data?.let { commentFromMap(postId, id, it) }
}
