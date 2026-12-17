package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.PendingOpEntity

/** Outbox of offline writes, consumed in FIFO order by SyncWorker. */
@Dao
interface PendingOpDao {
    @Insert
    suspend fun insert(op: PendingOpEntity): Long

    /** Oldest first, at most [limit] operations. */
    @Query("SELECT * FROM pending_ops ORDER BY createdAt ASC, id ASC LIMIT :limit")
    suspend fun getAll(limit: Int): List<PendingOpEntity>

    @Query("SELECT COUNT(*) FROM pending_ops")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM pending_ops WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE pending_ops SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementAttempts(id: Long)

    @Query("DELETE FROM pending_ops")
    suspend fun deleteAll()
}
