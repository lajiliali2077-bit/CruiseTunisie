package tn.cruisetunisie.data.remote

import tn.cruisetunisie.core.GeoUtils
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.PolylineCodec
import kotlin.math.roundToInt

/**
 * Route used when OSRM cannot answer (no network, server down): straight lines between the points,
 * at an average 60 km/h. Pure Kotlin, tested on the JVM.
 */
object RouteFallback {

    const val AVERAGE_SPEED_KMH = 60.0

    fun straightLine(points: List<LatLng>): RouteResult {
        val km = points.zipWithNext { a, b -> GeoUtils.distanceKm(a, b) }.sum()
        return RouteResult(
            polyline = PolylineCodec.encode(points),
            distanceKm = km,
            durationMin = (km / AVERAGE_SPEED_KMH * 60.0).roundToInt(),
            isFallback = true,
        )
    }
}
