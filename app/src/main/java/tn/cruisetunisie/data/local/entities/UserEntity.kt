package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val uid: String,
    val username: String,
    val displayName: String,
    val email: String,
    val role: Role = Role.MEMBER,
    val banned: Boolean = false,
    val bio: String = "",
    val carBrand: String? = null,
    val carModel: String? = null,
    val carYear: Int? = null,
    val carColor: String? = null,
    val carPhotoUrl: String? = null,
    val avatarUrl: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
