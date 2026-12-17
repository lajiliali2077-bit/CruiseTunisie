package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "group_members",
    primaryKeys = ["groupId", "uid"],
    indices = [Index("uid")],
)
data class GroupMemberEntity(
    val groupId: String,
    val uid: String,
    val role: GroupRole,
    val displayName: String,
    val joinedAt: Long,
    val updatedAt: Long,
)
