package tn.cruisetunisie.ui.events.create

import tn.cruisetunisie.core.EventError
import tn.cruisetunisie.core.EventValidator
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** What a long press on the map places (SORTIE only; a CAR_MEET always places its single meeting point). */
enum class PlaceMode { MEETING, STOP, DESTINATION }

/** Small pure helpers of the creation wizard (no Android types, JVM-testable). */
object CreateEventRules {

    /** The wizard step that owns an error, so publishing can jump back to the step to fix. */
    fun stepOf(error: EventError): EventValidator.Step = when (error) {
        EventError.TYPE_REQUIRED -> EventValidator.Step.TYPE
        EventError.TITLE_REQUIRED,
        EventError.TITLE_TOO_LONG,
        EventError.DESCRIPTION_TOO_LONG,
        EventError.PHONE_INVALID -> EventValidator.Step.DETAILS
        EventError.DATE_REQUIRED,
        EventError.DATE_IN_PAST -> EventValidator.Step.DATE
        EventError.MEETING_REQUIRED,
        EventError.DESTINATION_REQUIRED,
        EventError.CAR_MEET_HAS_ROUTE -> EventValidator.Step.PLACES
        EventError.GROUPS_REQUIRED -> EventValidator.Step.VISIBILITY
        EventError.CAPACITY_RANGE -> EventValidator.Step.CAPACITY
    }

    /**
     * MaterialDatePicker returns the chosen day as UTC midnight; MaterialTimePicker returns local hour/minute.
     * Combines both into the local departure instant.
     */
    fun composeStartAt(dateUtcMs: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(dateUtcMs).atZone(ZoneOffset.UTC).toLocalDate()
            .atTime(hour, minute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    /** Splits a duration in minutes into (hours, minutes) for « 1 h 05 » / « 45 min ». */
    fun durationParts(totalMinutes: Int): Pair<Int, Int> {
        val safe = totalMinutes.coerceAtLeast(0)
        return safe / 60 to safe % 60
    }
}
