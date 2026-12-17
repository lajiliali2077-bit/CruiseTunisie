package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Group chat message: text, voice note (audioUrl) or picture (imageUrl). */
@Entity(tableName = "messages", indices = [Index("groupId")])
data class MessageEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val senderId: String,
    val senderName: String,
    val text: String? = null,
    val audioUrl: String? = null,
    val imageUrl: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
