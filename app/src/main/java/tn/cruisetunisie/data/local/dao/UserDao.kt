package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.UserEntity

@Dao
interface UserDao {
    @Query("SELECT * FROM users ORDER BY displayName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE uid = :uid")
    fun observeById(uid: String): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE uid IN (:uids) ORDER BY displayName COLLATE NOCASE ASC")
    fun observeByIds(uids: List<String>): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE uid = :uid")
    suspend fun getById(uid: String): UserEntity?

    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    suspend fun getByUsername(username: String): UserEntity?

    @Upsert
    suspend fun upsert(entity: UserEntity)

    @Upsert
    suspend fun upsertAll(list: List<UserEntity>)

    @Query("DELETE FROM users WHERE uid = :uid")
    suspend fun delete(uid: String)

    @Query("DELETE FROM users")
    suspend fun deleteAll()
}
