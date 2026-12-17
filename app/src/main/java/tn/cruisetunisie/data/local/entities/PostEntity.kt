package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Forum post. likedByMe is local-only (derived from posts/{pid}/likes/{myUid}). */
@Entity(tableName = "posts")
data class PostEntity(
    @PrimaryKey val id: String,
    val authorId: String,
    val authorName: String,
    val text: String,
    val mediaUrl: String? = null,
    val mediaType: MediaType? = null,
    val tags: List<String> = emptyList(),
    val likeCount: Int = 0,
    val commentCount: Int = 0,
    val likedByMe: Boolean = false,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)
