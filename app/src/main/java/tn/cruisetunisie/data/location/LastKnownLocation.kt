package tn.cruisetunisie.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.core.LatLng
import kotlin.coroutines.cancellation.CancellationException

/**
 * Last position known by Google Play services (cheap, no GPS fix requested), used for the
 * "distance from me" of the event list. Null without location permission or when unknown.
 */
object LastKnownLocation {

    private const val TIMEOUT_MS = 3_000L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked just above by hasPermission()
    suspend fun get(context: Context): LatLng? {
        if (!hasPermission(context)) return null
        return try {
            val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
            val loc = withTimeout(TIMEOUT_MS) { client.lastLocation.await() } ?: return null
            LatLng(loc.latitude, loc.longitude)
        } catch (_: TimeoutCancellationException) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null // SecurityException (permission revoked meanwhile), Play services missing...
        }
    }
}
