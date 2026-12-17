package tn.cruisetunisie.data.remote.mappers

/**
 * Tolerant readers for Firestore data maps (DocumentSnapshot.getData()).
 * Firestore returns Long for integers and Double for decimals; a value written as 36 may come back as a Long,
 * so every number goes through [Number]. Pure Kotlin: usable from JVM tests and from JsonMaps.fromJson output.
 */
internal object MapReads {

    fun string(map: Map<String, Any?>, key: String): String? = map[key] as? String

    fun stringOr(map: Map<String, Any?>, key: String, default: String = ""): String = string(map, key) ?: default

    fun long(map: Map<String, Any?>, key: String): Long? = (map[key] as? Number)?.toLong()

    fun longOr(map: Map<String, Any?>, key: String, default: Long = 0L): Long = long(map, key) ?: default

    fun int(map: Map<String, Any?>, key: String): Int? = (map[key] as? Number)?.toInt()

    fun double(map: Map<String, Any?>, key: String): Double? = (map[key] as? Number)?.toDouble()

    fun bool(map: Map<String, Any?>, key: String, default: Boolean = false): Boolean = map[key] as? Boolean ?: default

    fun stringList(map: Map<String, Any?>, key: String): List<String> =
        (map[key] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

    fun subMap(map: Map<String, Any?>, key: String): Map<String, Any?>? = asStringMap(map[key])

    fun mapList(map: Map<String, Any?>, key: String): List<Map<String, Any?>> =
        (map[key] as? List<*>)?.mapNotNull { asStringMap(it) } ?: emptyList()

    /** Copies any Map<*, *> into a Map<String, Any?> without an unchecked cast. */
    fun asStringMap(value: Any?): Map<String, Any?>? =
        (value as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }

    inline fun <reified E : Enum<E>> enumOr(map: Map<String, Any?>, key: String, default: E): E {
        val raw = string(map, key) ?: return default
        return enumValues<E>().firstOrNull { it.name == raw } ?: default
    }

    inline fun <reified E : Enum<E>> enumOrNull(map: Map<String, Any?>, key: String): E? {
        val raw = string(map, key) ?: return null
        return enumValues<E>().firstOrNull { it.name == raw }
    }
}
