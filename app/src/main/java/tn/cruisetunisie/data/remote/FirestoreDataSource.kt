package tn.cruisetunisie.data.remote

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

/**
 * Thin wrapper around Firestore working with document paths ("users/u1", "groups/g1/messages/m1").
 * Firestore is only touched when Firebase is configured; otherwise every call throws
 * [FirebaseNotConfiguredException], which callers map to a French message via [FirebaseErrors].
 */
class FirestoreDataSource(private val firebase: FirebaseAvailability) {

    val db: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }

    private fun checked(): FirebaseFirestore {
        if (!firebase.isConfigured) throw FirebaseNotConfiguredException()
        return db
    }

    suspend fun set(path: String, data: Map<String, Any?>, merge: Boolean = true) {
        val ref = checked().document(path)
        if (merge) ref.set(data, SetOptions.merge()).await() else ref.set(data).await()
    }

    suspend fun update(path: String, data: Map<String, Any?>) {
        checked().document(path).update(data).await()
    }

    suspend fun delete(path: String) {
        checked().document(path).delete().await()
    }

    /** Returns the document, or null if it does not exist. */
    suspend fun get(path: String): DocumentSnapshot? {
        val snap = checked().document(path).get().await()
        return if (snap.exists()) snap else null
    }

    /** Real-time listener on [query]; remember to call remove() on the returned registration. */
    fun listen(
        query: Query,
        onDocs: (List<DocumentSnapshot>) -> Unit,
        onError: (Exception) -> Unit,
    ): ListenerRegistration = query.addSnapshotListener { snapshot, error ->
        if (error != null) onError(error) else onDocs(snapshot?.documents.orEmpty())
    }
}

/**
 * Converts Firestore-style maps to JSON and back, to store offline writes in PendingOpEntity.payloadJson.
 * Nested maps and lists are supported; integers come back as Long and decimals as Double
 * (note: org.json writes 36.0 as "36", which comes back as Long 36 — mappers read numbers as Number).
 */
object JsonMaps {

    fun toJson(map: Map<String, Any?>): String = mapToJson(map).toString()

    fun fromJson(json: String): Map<String, Any?> = jsonToMap(JSONObject(json))

    private fun mapToJson(map: Map<*, *>): JSONObject {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k.toString(), wrap(v))
        return obj
    }

    private fun wrap(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> mapToJson(value)
        is Iterable<*> -> JSONArray().apply { value.forEach { put(wrap(it)) } }
        is Array<*> -> JSONArray().apply { value.forEach { put(wrap(it)) } }
        is Enum<*> -> value.name
        is Int -> value.toLong()
        is Float -> value.toDouble()
        is Number, is Boolean, is String -> value
        else -> value.toString()
    }

    private fun jsonToMap(obj: JSONObject): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = unwrap(obj.get(k))
        }
        return out
    }

    private fun unwrap(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> jsonToMap(value)
        is JSONArray -> List(value.length()) { i -> unwrap(value.get(i)) }
        is Int -> value.toLong()
        is Long -> value
        is Float -> value.toDouble()
        is Double -> value
        is Number -> if (value.toDouble() % 1.0 == 0.0) value.toLong() else value.toDouble()
        else -> value
    }
}
