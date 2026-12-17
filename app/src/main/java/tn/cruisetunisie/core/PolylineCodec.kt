package tn.cruisetunisie.core

import kotlin.math.roundToLong

/** Google Encoded Polyline Algorithm (the format returned by OSRM with geometries=polyline). */
object PolylineCodec {

    fun encode(points: List<LatLng>, precision: Int = 5): String {
        val factor = pow10(precision)
        val sb = StringBuilder()
        var prevLat = 0L
        var prevLng = 0L
        for (p in points) {
            val lat = (p.lat * factor).roundToLong()
            val lng = (p.lng * factor).roundToLong()
            encodeValue(lat - prevLat, sb)
            encodeValue(lng - prevLng, sb)
            prevLat = lat
            prevLng = lng
        }
        return sb.toString()
    }

    fun decode(encoded: String, precision: Int = 5): List<LatLng> {
        val factor = pow10(precision)
        val result = ArrayList<LatLng>()
        var index = 0
        var lat = 0L
        var lng = 0L
        while (index < encoded.length) {
            val dLat = decodeValue(encoded, index).also { index = it.second }.first
            val dLng = decodeValue(encoded, index).also { index = it.second }.first
            lat += dLat
            lng += dLng
            result.add(LatLng(lat / factor, lng / factor))
        }
        return result
    }

    private fun pow10(precision: Int): Double {
        var f = 1.0
        repeat(precision) { f *= 10.0 }
        return f
    }

    private fun encodeValue(value: Long, sb: StringBuilder) {
        var v = if (value < 0) (value shl 1).inv() else value shl 1
        while (v >= 0x20) {
            sb.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
            v = v shr 5
        }
        sb.append((v.toInt() + 63).toChar())
    }

    /** Returns the decoded value and the index just after it. */
    private fun decodeValue(s: String, start: Int): Pair<Long, Int> {
        var index = start
        var shift = 0
        var result = 0L
        while (index < s.length) {
            val b = s[index++].code - 63
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val value = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        return value to index
    }
}
