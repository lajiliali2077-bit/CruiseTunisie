package tn.cruisetunisie.ui.settings

import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.data.local.Units
import kotlin.math.roundToInt

/** Pure conversion and French formatting of the default radius (tested on the JVM). */
object DistanceFormat {

    const val KM_PER_MILE = 1.609344
    const val RADIUS_MIN_KM = 5
    const val RADIUS_MAX_KM = 200
    const val RADIUS_STEP_KM = 5

    fun kmToMiles(km: Double): Double = km / KM_PER_MILE

    /** Number part of the radius in the chosen unit: 50 km -> "50", in miles -> "31,1". */
    fun radiusNumber(km: Int, units: Units): String = when (units) {
        Units.KM -> DateFormats.formatKm(km.toDouble())
        Units.MILES -> DateFormats.formatKm(kmToMiles(km.toDouble()))
    }

    /** Keeps a stored radius on the slider grid (5..200, step 5); the slider crashes on off-grid values. */
    fun snapRadius(km: Int): Int {
        val clamped = km.coerceIn(RADIUS_MIN_KM, RADIUS_MAX_KM)
        val steps = ((clamped - RADIUS_MIN_KM).toDouble() / RADIUS_STEP_KM).roundToInt()
        return RADIUS_MIN_KM + steps * RADIUS_STEP_KM
    }
}
