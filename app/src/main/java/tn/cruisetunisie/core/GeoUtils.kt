package tn.cruisetunisie.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A geographic point in decimal degrees (pure Kotlin, independent of osmdroid). */
data class LatLng(val lat: Double, val lng: Double)

/** Pure geo math (haversine), testable on the JVM. */
object GeoUtils {

    const val EARTH_RADIUS_M = 6_371_008.8
    private const val KM_PER_MILE = 1.609344

    fun distanceMeters(a: LatLng, b: LatLng): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = lat2 - lat1
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(h)))
    }

    fun distanceKm(a: LatLng, b: LatLng): Double = distanceMeters(a, b) / 1000.0

    fun isWithin(a: LatLng, b: LatLng, meters: Double): Boolean = distanceMeters(a, b) <= meters

    /** Index of the point nearest to [pos] among those within [meters], or null if none. */
    fun nearestIndexWithin(pos: LatLng, points: List<LatLng>, meters: Double): Int? {
        var best: Int? = null
        var bestDist = Double.MAX_VALUE
        points.forEachIndexed { i, p ->
            val d = distanceMeters(pos, p)
            if (d <= meters && d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    fun kmToMiles(km: Double): Double = km / KM_PER_MILE
}
