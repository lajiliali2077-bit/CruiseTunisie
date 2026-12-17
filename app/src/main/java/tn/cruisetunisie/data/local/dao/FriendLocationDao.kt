package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.FriendLocationEntity

@Dao
interface FriendLocationDao {
    @Query("SELECT * FROM friend_locations ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<FriendLocationEntity>>

    /** Positions refreshed after [since] (older ones are considered stale on the map). */
    @Query("SELECT * FROM friend_locations WHERE updatedAt >= :since ORDER BY updatedAt DESC")
    fun observeRecent(since: Long): Flow<List<FriendLocationEntity>>

    @Query("SELECT * FROM friend_locations WHERE uid = :uid")
    fun observeById(uid: String): Flow<FriendLocationEntity?>

    @Query("SELECT * FROM friend_locations WHERE uid = :uid")
    suspend fun getById(uid: String): FriendLocationEntity?

    @Upsert
    suspend fun upsert(entity: FriendLocationEntity)

    @Upsert
    suspend fun upsertAll(list: List<FriendLocationEntity>)

    @Query("DELETE FROM friend_locations WHERE uid = :uid")
    suspend fun delete(uid: String)

    @Query("DELETE FROM friend_locations")
    suspend fun deleteAll()
}
