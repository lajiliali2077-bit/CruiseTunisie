package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.PostEntity

@Dao
interface PostDao {
    /** All posts including hidden ones (admin moderation view). */
    @Query("SELECT * FROM posts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PostEntity>>

    /** Forum feed: visible posts, pinned first, then newest first. */
    @Query("SELECT * FROM posts WHERE hidden = 0 ORDER BY pinned DESC, createdAt DESC")
    fun observeFeed(): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE authorId = :uid AND hidden = 0 ORDER BY createdAt DESC")
    fun observeByAuthor(uid: String): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE id = :id")
    fun observeById(id: String): Flow<PostEntity?>

    @Query("SELECT * FROM posts WHERE id = :id")
    suspend fun getById(id: String): PostEntity?

    @Query("UPDATE posts SET likedByMe = :liked, likeCount = :likeCount WHERE id = :id")
    suspend fun setLiked(id: String, liked: Boolean, likeCount: Int)

    @Upsert
    suspend fun upsert(entity: PostEntity)

    @Upsert
    suspend fun upsertAll(list: List<PostEntity>)

    @Query("DELETE FROM posts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM posts")
    suspend fun deleteAll()
}
