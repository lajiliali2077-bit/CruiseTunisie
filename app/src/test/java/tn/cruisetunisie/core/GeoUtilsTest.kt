package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoUtilsTest {

    private val tunis = LatLng(36.8065, 10.1815)
    private val sousse = LatLng(35.8256, 10.6360)

    @Test fun tunisToSousse() {
        val km = GeoUtils.distanceKm(tunis, sousse)
        assertTrue("got $km", km in 115.0..125.0)
        assertEquals(km, GeoUtils.distanceKm(sousse, tunis), 1e-9)
    }

    @Test fun zeroDistance() {
        assertEquals(0.0, GeoUtils.distanceMeters(tunis, tunis), 1e-9)
    }

    @Test fun isWithin() {
        val near = LatLng(36.8070, 10.1815) // ~55 m north
        assertTrue(GeoUtils.isWithin(tunis, near, 100.0))
        assertFalse(GeoUtils.isWithin(tunis, near, 10.0))
    }

    @Test fun nearestIndexWithin() {
        val points = listOf(sousse, LatLng(36.8100, 10.1815), LatLng(36.8075, 10.1815))
        assertEquals(2, GeoUtils.nearestIndexWithin(tunis, points, 500.0))
        assertNull(GeoUtils.nearestIndexWithin(tunis, points, 50.0))
        assertNull(GeoUtils.nearestIndexWithin(tunis, emptyList(), 500.0))
    }

    @Test fun kmToMiles() {
        assertEquals(1.0, GeoUtils.kmToMiles(1.609344), 1e-9)
    }
}
