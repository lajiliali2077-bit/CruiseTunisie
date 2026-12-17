package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Last known position of a friend / group co-member, cached for the map. */
@Entity(tableName = "friend_locations")
data class FriendLocationEntity(
    @PrimaryKey val uid: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val lat: Double,
    val lng: Double,
    val speedKmh: Double? = null,
    val updatedAt: Long,
)
