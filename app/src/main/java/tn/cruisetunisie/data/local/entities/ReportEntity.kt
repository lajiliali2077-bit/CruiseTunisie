package tn.cruisetunisie.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Moderation report (targetType: "POST", "EVENT", "USER", ...; status: "OPEN", "RESOLVED"). */
@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    val targetType: String,
    val targetId: String,
    val reporterId: String,
    val reason: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
)
