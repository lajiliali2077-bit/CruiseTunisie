package tn.cruisetunisie.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.GeoUtils
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.PolylineCodec

class RouteFallbackTest {

    private val tunis = LatLng(36.8065, 10.1815)
    private val hammamet = LatLng(36.4000, 10.6167)
    private val sousse = LatLng(35.8256, 10.6360)

    @Test fun sumsLegDistancesAt60KmH() {
        val pts = listOf(tunis, hammamet, sousse)
        val r = RouteFallback.straightLine(pts)
        val expected = GeoUtils.distanceKm(tunis, hammamet) + GeoUtils.distanceKm(hammamet, sousse)
        assertEquals(expected, r.distanceKm, 1e-9)
        assertEquals(Math.round(expected).toInt(), r.durationMin) // 60 km/h: 1 km per minute
        assertTrue(r.isFallback)
    }

    @Test fun polylineGoesThroughThePoints() {
        val pts = listOf(tunis, hammamet, sousse)
        val decoded = PolylineCodec.decode(RouteFallback.straightLine(pts).polyline)
        assertEquals(3, decoded.size)
        decoded.zip(pts).forEach { (d, p) ->
            assertEquals(p.lat, d.lat, 1e-5)
            assertEquals(p.lng, d.lng, 1e-5)
        }
    }

    @Test fun singlePointHasZeroLength() {
        val r = RouteFallback.straightLine(listOf(tunis))
        assertEquals(0.0, r.distanceKm, 0.0)
        assertEquals(0, r.durationMin)
    }
}
