package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A write made offline, waiting to be pushed to Firestore by SyncWorker (outbox pattern). */
@Entity(tableName = "pending_ops")
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val op: OpType,
    val collection: String,
    val docId: String,
    val payloadJson: String,
    val createdAt: Long,
    val attempts: Int = 0,
)
