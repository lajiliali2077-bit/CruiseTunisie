package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DateFormatsTest {

    private val tunis: ZoneId = ZoneId.of("Africa/Tunis")
    private val sample = ZonedDateTime.of(2026, 12, 17, 19, 30, 0, 0, tunis).toInstant().toEpochMilli()

    @Test fun frenchDateTime() {
        assertEquals("17 déc. 2026 à 19:30", DateFormats.formatDateTime(sample, tunis))
        assertEquals("17 déc. 2026", DateFormats.formatDate(sample, tunis))
        assertEquals("19:30", DateFormats.formatTime(sample, tunis))
    }

    @Test fun formatKm() {
        assertEquals("12,5", DateFormats.formatKm(12.5))
        assertEquals("12", DateFormats.formatKm(12.0))
        assertEquals("0,3", DateFormats.formatKm(0.25))
        assertEquals("118,4", DateFormats.formatKm(118.42))
        assertEquals("12,5", 12.5.format1())
    }

    @Test fun agoBoundaries() {
        val now = 1_000_000_000_000L
        assertEquals(DateFormats.Ago.JustNow, DateFormats.ago(now, now))
        assertEquals(DateFormats.Ago.JustNow, DateFormats.ago(now, now - 59_999))
        assertEquals(DateFormats.Ago.JustNow, DateFormats.ago(now, now + 5_000))
        assertEquals(DateFormats.Ago.Minutes(1), DateFormats.ago(now, now - 60_000))
        assertEquals(DateFormats.Ago.Minutes(59), DateFormats.ago(now, now - 3_599_999))
        assertEquals(DateFormats.Ago.Hours(1), DateFormats.ago(now, now - 3_600_000))
        assertEquals(DateFormats.Ago.Hours(23), DateFormats.ago(now, now - 86_399_999))
        assertEquals(DateFormats.Ago.Days(1), DateFormats.ago(now, now - 86_400_000))
        assertEquals(DateFormats.Ago.Days(3), DateFormats.ago(now, now - 3 * 86_400_000L - 1))
    }

    @Test fun countdown() {
        val ms = ((2L * 86_400 + 3 * 3_600 + 4 * 60 + 5) * 1000) + 999
        assertEquals(DateFormats.Countdown(2, 3, 4, 5), DateFormats.countdown(ms))
        assertEquals(DateFormats.Countdown(0, 0, 0, 0), DateFormats.countdown(-1_000))
        assertEquals(DateFormats.Countdown(0, 0, 0, 0), DateFormats.countdown(0))
    }

    @Test fun clockAndStopwatch() {
        assertEquals("01:02:03", DateFormats.formatClock(1, 2, 3))
        assertEquals("00:00:00", DateFormats.formatStopwatch(0))
        assertEquals("00:00:00", DateFormats.formatStopwatch(-5_000))
        assertEquals("25:03:07", DateFormats.formatStopwatch((25L * 3_600 + 3 * 60 + 7) * 1000 + 500))
    }
}
