package tn.cruisetunisie.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import tn.cruisetunisie.R
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.Result
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/** A computed route: encoded polyline (precision 5), length and driving time. */
data class RouteResult(
    val polyline: String,
    val distanceKm: Double,
    val durationMin: Int,
    /** True when OSRM failed and the route is made of straight lines ([RouteFallback]). */
    val isFallback: Boolean,
)

/**
 * Road routing with the public OSRM demo server (no API key). Plain HttpURLConnection on Dispatchers.IO.
 * Every error is mapped to a French string; the UI can then offer [straightLineFallback].
 */
class OsrmApi(private val baseUrl: String = BASE_URL) {

    suspend fun route(points: List<LatLng>): Result<RouteResult> = withContext(Dispatchers.IO) {
        if (points.size < 2) return@withContext Result.Failure(R.string.event_error_route_points)
        val coords = points.joinToString(";") { String.format(Locale.ROOT, "%.6f,%.6f", it.lng, it.lat) }
        val url = URL("$baseUrl/route/v1/driving/$coords?overview=full&geometries=polyline")
        var conn: HttpURLConnection? = null
        try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val status = conn.responseCode
            val body = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }
                .orEmpty()
            parse(status, body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Result.Failure(R.string.event_error_route_network, e)
        } catch (e: JSONException) {
            Result.Failure(R.string.event_error_route_failed, e)
        } catch (e: Exception) {
            Result.Failure(R.string.event_error_route_failed, e)
        } finally {
            conn?.disconnect()
        }
    }

    /** Straight-line route between the points (offline fallback). */
    fun straightLineFallback(points: List<LatLng>): RouteResult = RouteFallback.straightLine(points)

    private fun parse(status: Int, body: String): Result<RouteResult> {
        if (body.isBlank()) {
            return Result.Failure(
                if (status == 429) R.string.event_error_route_busy else R.string.event_error_route_failed,
            )
        }
        val json = JSONObject(body)
        val code = json.optString("code")
        if (code != "Ok") {
            val res = when (code) {
                "NoRoute", "NoSegment" -> R.string.event_error_route_not_found
                "TooBig" -> R.string.event_error_route_too_big
                else -> if (status == 429) R.string.event_error_route_busy else R.string.event_error_route_failed
            }
            return Result.Failure(res)
        }
        val routes = json.optJSONArray("routes")
        if (routes == null || routes.length() == 0) return Result.Failure(R.string.event_error_route_not_found)
        val r = routes.getJSONObject(0)
        return Result.Success(
            RouteResult(
                polyline = r.optString("geometry"),
                distanceKm = r.optDouble("distance", 0.0) / 1000.0,
                durationMin = (r.optDouble("duration", 0.0) / 60.0).roundToInt(),
                isFallback = false,
            ),
        )
    }

    private companion object {
        const val BASE_URL = "https://router.project-osrm.org"
        const val TIMEOUT_MS = 10_000
        const val USER_AGENT = "CruiseTunisie-Android"
    }
}
