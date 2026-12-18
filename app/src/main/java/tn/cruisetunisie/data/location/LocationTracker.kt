package tn.cruisetunisie.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import tn.cruisetunisie.core.LatLng

/** One GPS fix: position, speed in km/h when the device knows it, and the fix time. */
data class LatLngFix(val point: LatLng, val speedKmh: Double?, val timeMs: Long)

/**
 * Live position (SPEC §5.4) from the fused location provider, as a cold Flow: updates start when the
 * Flow is collected and stop as soon as the collector goes away (screen stopped), which saves battery.
 * Without location permission the Flow completes without emitting anything.
 */
class LocationTracker(context: Context) {

    private val appContext = context.applicationContext
    private val client by lazy { LocationServices.getFusedLocationProviderClient(appContext) }

    @SuppressLint("MissingPermission") // checked by LastKnownLocation.hasPermission just before
    fun updates(intervalMs: Long): Flow<LatLngFix> = callbackFlow {
        if (!LastKnownLocation.hasPermission(appContext)) {
            close()
            return@callbackFlow
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it.toFix()) }
            }
        }
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            close() // permission revoked between the check and the request
            return@callbackFlow
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    private fun Location.toFix(): LatLngFix = LatLngFix(
        point = LatLng(latitude, longitude),
        speedKmh = if (hasSpeed()) speed * MS_TO_KMH else null,
        timeMs = time,
    )

    private companion object {
        const val MS_TO_KMH = 3.6
    }
}
