package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.ReportEntity

/** reports/{rid}: targetType, targetId, reporterId, reason, status, createdAt (+ updatedAt). */
fun ReportEntity.toMap(): Map<String, Any?> = mapOf(
    "targetType" to targetType,
    "targetId" to targetId,
    "reporterId" to reporterId,
    "reason" to reason,
    "status" to status,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
)

fun reportFromMap(id: String, map: Map<String, Any?>): ReportEntity {
    val createdAt = MapReads.longOr(map, "createdAt")
    return ReportEntity(
        id = id,
        targetType = MapReads.stringOr(map, "targetType"),
        targetId = MapReads.stringOr(map, "targetId"),
        reporterId = MapReads.stringOr(map, "reporterId"),
        reason = MapReads.stringOr(map, "reason"),
        status = MapReads.stringOr(map, "status", "OPEN"),
        createdAt = createdAt,
        updatedAt = MapReads.long(map, "updatedAt") ?: createdAt,
    )
}

fun DocumentSnapshot.toReportEntity(): ReportEntity? = data?.let { reportFromMap(id, it) }
