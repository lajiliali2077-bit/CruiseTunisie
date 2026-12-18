package tn.cruisetunisie.core

import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Pure French (Locale.FRANCE) date/time/distance formatting, testable on the JVM. */
object DateFormats {

    private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy 'à' HH:mm", Locale.FRANCE)
    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRANCE)
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE)

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS

    /** "17 déc. 2026 à 19:30" */
    fun formatDateTime(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DATE_TIME.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /** "17 déc. 2026" */
    fun formatDate(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DATE.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /** "19:30" */
    fun formatTime(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        TIME.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /**
     * 12.5 -> "12,5"; 12.0 -> "12"; 10415.94 -> "10 415,9" (one decimal max, French comma,
     * thousands grouped with the Locale.FRANCE separator, a no-break space).
     */
    fun formatKm(km: Double): String {
        val df = DecimalFormat("#,##0.#", DecimalFormatSymbols(Locale.FRANCE))
        df.roundingMode = RoundingMode.HALF_UP
        return df.format(km)
    }

    /** A distance ready for a "%d m" or "%s km" string resource. */
    sealed class Distance {
        /** Under 1 km, rounded to 10 m: 0.343 km -> Meters(340). */
        data class Meters(val meters: Int) : Distance()
        /** From 1 km, French number: 10415.94 km -> Km("10 415,9"). */
        data class Km(val text: String) : Distance()
    }

    /** Picks metres below 1 km (rounded to 10 m), kilometres above. Negative values count as 0. */
    fun distance(km: Double): Distance {
        val safe = km.coerceAtLeast(0.0)
        val meters = Math.round(safe * 100.0).toInt() * 10
        return if (meters < 1000) Distance.Meters(meters) else Distance.Km(formatKm(safe))
    }

    /** Relative time bucket for "il y a X min" (the UI maps it to French plurals). */
    sealed class Ago {
        data object JustNow : Ago()
        data class Minutes(val n: Int) : Ago()
        data class Hours(val n: Int) : Ago()
        data class Days(val n: Int) : Ago()
    }

    fun ago(nowMs: Long, thenMs: Long): Ago {
        val diff = nowMs - thenMs
        return when {
            diff < MINUTE_MS -> Ago.JustNow
            diff < HOUR_MS -> Ago.Minutes((diff / MINUTE_MS).toInt())
            diff < DAY_MS -> Ago.Hours((diff / HOUR_MS).toInt())
            else -> Ago.Days((diff / DAY_MS).toInt())
        }
    }

    data class Countdown(val days: Int, val hours: Int, val minutes: Int, val seconds: Int)

    /** Splits a remaining duration; negative values give all zeros. */
    fun countdown(remainingMs: Long): Countdown {
        if (remainingMs <= 0L) return Countdown(0, 0, 0, 0)
        val totalSec = remainingMs / 1000
        return Countdown(
            days = (totalSec / 86_400).toInt(),
            hours = ((totalSec % 86_400) / 3_600).toInt(),
            minutes = ((totalSec % 3_600) / 60).toInt(),
            seconds = (totalSec % 60).toInt(),
        )
    }

    /** "HH:MM:SS" */
    fun formatClock(hours: Int, minutes: Int, seconds: Int): String =
        String.format(Locale.FRANCE, "%02d:%02d:%02d", hours, minutes, seconds)

    /** Elapsed time "HH:MM:SS"; hours are not capped at 24 (e.g. "25:03:07"). */
    fun formatStopwatch(elapsedMs: Long): String {
        val totalSec = (elapsedMs.coerceAtLeast(0L)) / 1000
        return formatClock((totalSec / 3_600).toInt(), ((totalSec % 3_600) / 60).toInt(), (totalSec % 60).toInt())
    }
}
