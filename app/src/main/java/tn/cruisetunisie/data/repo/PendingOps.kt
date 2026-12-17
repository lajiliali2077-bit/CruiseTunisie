package tn.cruisetunisie.data.repo

import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PendingOpEntity
import tn.cruisetunisie.data.remote.JsonMaps

/**
 * Outbox pattern: records a write in Room (pending_ops) and asks WorkManager to push it to Firestore
 * as soon as the network allows. [collection] may be a sub-path such as "groups/g1/messages".
 */
suspend fun AppContainer.enqueueOp(op: OpType, collection: String, docId: String, data: Map<String, Any?>) {
    db.pendingOpDao().insert(
        PendingOpEntity(
            op = op,
            collection = collection,
            docId = docId,
            payloadJson = JsonMaps.toJson(data),
            createdAt = System.currentTimeMillis(),
        ),
    )
    syncManager.requestSync()
}
