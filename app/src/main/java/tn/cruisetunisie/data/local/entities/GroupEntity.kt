package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

// "groups" avoided: GROUPS is an SQLite keyword (window frames) and would need quoting in every query.
@Entity(tableName = "cruise_groups")
data class GroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val coverUrl: String? = null,
    val ownerId: String,
    val isPublic: Boolean,
    val inviteCode: String,
    val memberIds: List<String>,
    val memberCount: Int,
    val updatedAt: Long,
)
