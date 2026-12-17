package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.FriendshipEntity

@Dao
interface FriendshipDao {
    @Query("SELECT * FROM friendships ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<FriendshipEntity>>

    @Query("SELECT * FROM friendships WHERE userA = :uid OR userB = :uid ORDER BY updatedAt DESC")
    fun observeForUser(uid: String): Flow<List<FriendshipEntity>>

    @Query("SELECT * FROM friendships WHERE id = :id")
    fun observeById(id: String): Flow<FriendshipEntity?>

    @Query("SELECT * FROM friendships WHERE id = :id")
    suspend fun getById(id: String): FriendshipEntity?

    @Query("SELECT * FROM friendships WHERE (userA = :uid OR userB = :uid) AND status = 'ACCEPTED'")
    suspend fun getAcceptedFor(uid: String): List<FriendshipEntity>

    @Upsert
    suspend fun upsert(entity: FriendshipEntity)

    @Upsert
    suspend fun upsertAll(list: List<FriendshipEntity>)

    @Query("DELETE FROM friendships WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM friendships")
    suspend fun deleteAll()
}
