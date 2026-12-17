package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.CommentEntity

@Dao
interface CommentDao {
    @Query("SELECT * FROM comments ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<CommentEntity>>

    @Query("SELECT * FROM comments WHERE postId = :postId ORDER BY createdAt ASC")
    fun observeByPost(postId: String): Flow<List<CommentEntity>>

    @Query("SELECT * FROM comments WHERE id = :id")
    fun observeById(id: String): Flow<CommentEntity?>

    @Query("SELECT * FROM comments WHERE id = :id")
    suspend fun getById(id: String): CommentEntity?

    @Upsert
    suspend fun upsert(entity: CommentEntity)

    @Upsert
    suspend fun upsertAll(list: List<CommentEntity>)

    @Query("DELETE FROM comments WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM comments WHERE postId = :postId")
    suspend fun deleteByPost(postId: String)

    @Query("DELETE FROM comments")
    suspend fun deleteAll()
}
