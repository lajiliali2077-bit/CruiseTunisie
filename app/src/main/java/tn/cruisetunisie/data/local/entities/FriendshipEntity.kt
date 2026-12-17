package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Friendship between two users; id is "uidA_uidB" with uids sorted, so the pair has a single document. */
@Entity(tableName = "friendships")
data class FriendshipEntity(
    @PrimaryKey val id: String,
    val userA: String,
    val userB: String,
    val requesterId: String,
    val status: FriendStatus,
    val updatedAt: Long,
) {
    /** The uid of the other user in this friendship, seen from [myUid]. */
    fun otherUid(myUid: String): String = if (userA == myUid) userB else userA

    companion object {
        /** Deterministic id for the pair (a, b), independent of the order. */
        fun idFor(a: String, b: String): String = if (a <= b) "${a}_$b" else "${b}_$a"
    }
}
