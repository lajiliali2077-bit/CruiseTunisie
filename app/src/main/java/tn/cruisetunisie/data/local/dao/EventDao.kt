package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.EventEntity

@Dao
interface EventDao {
    @Query("SELECT * FROM events ORDER BY startAt ASC")
    fun observeAll(): Flow<List<EventEntity>>

    /** Visible, not cancelled events that have not started yet or are ongoing, soonest first. */
    @Query(
        "SELECT * FROM events WHERE hidden = 0 AND status != 'CANCELLED' " +
            "AND (startAt >= :now OR status = 'ONGOING') ORDER BY startAt ASC",
    )
    fun observeUpcoming(now: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE organizerId = :uid ORDER BY startAt DESC")
    fun observeByOrganizer(uid: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE id = :id")
    fun observeById(id: String): Flow<EventEntity?>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun getById(id: String): EventEntity?

    @Upsert
    suspend fun upsert(entity: EventEntity)

    @Upsert
    suspend fun upsertAll(list: List<EventEntity>)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM events")
    suspend fun deleteAll()
}
