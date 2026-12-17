package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolylineCodecTest {

    private val googlePoints = listOf(LatLng(38.5, -120.2), LatLng(40.7, -120.95), LatLng(43.252, -126.453))
    private val googleEncoded = "_p~iF~ps|U_ulLnnqC_mqNvxq`@"

    @Test fun encodeGoogleExample() {
        assertEquals(googleEncoded, PolylineCodec.encode(googlePoints))
    }

    @Test fun decodeGoogleExample() {
        val decoded = PolylineCodec.decode(googleEncoded)
        assertEquals(googlePoints.size, decoded.size)
        decoded.zip(googlePoints).forEach { (d, e) ->
            assertEquals(e.lat, d.lat, 1e-5)
            assertEquals(e.lng, d.lng, 1e-5)
        }
    }

    @Test fun roundTripTunisianRoute() {
        val route = listOf(
            LatLng(36.80649, 10.18153), // Tunis
            LatLng(36.4000, 10.6167), // Hammamet
            LatLng(35.82539, 10.63699), // Sousse
            LatLng(35.7643, 10.8113), // Monastir
        )
        val decoded = PolylineCodec.decode(PolylineCodec.encode(route))
        assertEquals(route.size, decoded.size)
        decoded.zip(route).forEach { (d, e) ->
            assertEquals(e.lat, d.lat, 1e-5)
            assertEquals(e.lng, d.lng, 1e-5)
        }
    }

    @Test fun roundTripPrecision6() {
        val pts = listOf(LatLng(36.806495, 10.181532), LatLng(-33.123456, -70.654321))
        val decoded = PolylineCodec.decode(PolylineCodec.encode(pts, 6), 6)
        decoded.zip(pts).forEach { (d, e) ->
            assertEquals(e.lat, d.lat, 1e-6)
            assertEquals(e.lng, d.lng, 1e-6)
        }
    }

    @Test fun emptyInput() {
        assertEquals("", PolylineCodec.encode(emptyList()))
        assertTrue(PolylineCodec.decode("").isEmpty())
    }
}
