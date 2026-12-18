package tn.cruisetunisie.ui.events.create

import org.junit.Assert.assertEquals
import org.junit.Test
import tn.cruisetunisie.core.EventError
import tn.cruisetunisie.core.EventValidator
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class CreateEventRulesTest {

    @Test
    fun stepOf_sendsEachErrorBackToTheStepThatOwnsIt() {
        assertEquals(EventValidator.Step.TYPE, CreateEventRules.stepOf(EventError.TYPE_REQUIRED))
        assertEquals(EventValidator.Step.DETAILS, CreateEventRules.stepOf(EventError.TITLE_REQUIRED))
        assertEquals(EventValidator.Step.DETAILS, CreateEventRules.stepOf(EventError.TITLE_TOO_LONG))
        assertEquals(EventValidator.Step.DETAILS, CreateEventRules.stepOf(EventError.DESCRIPTION_TOO_LONG))
        assertEquals(EventValidator.Step.DATE, CreateEventRules.stepOf(EventError.DATE_REQUIRED))
        assertEquals(EventValidator.Step.DATE, CreateEventRules.stepOf(EventError.DATE_IN_PAST))
        assertEquals(EventValidator.Step.PLACES, CreateEventRules.stepOf(EventError.MEETING_REQUIRED))
        assertEquals(EventValidator.Step.PLACES, CreateEventRules.stepOf(EventError.DESTINATION_REQUIRED))
        assertEquals(EventValidator.Step.PLACES, CreateEventRules.stepOf(EventError.CAR_MEET_HAS_ROUTE))
        assertEquals(EventValidator.Step.VISIBILITY, CreateEventRules.stepOf(EventError.GROUPS_REQUIRED))
        assertEquals(EventValidator.Step.CAPACITY, CreateEventRules.stepOf(EventError.CAPACITY_RANGE))
    }

    @Test
    fun composeStartAt_combinesUtcDayWithLocalTime() {
        val tunis = ZoneId.of("Africa/Tunis")
        val dayUtc = LocalDate.of(2026, 12, 17).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val expected = ZonedDateTime.of(2026, 12, 17, 19, 30, 0, 0, tunis).toInstant().toEpochMilli()
        assertEquals(expected, CreateEventRules.composeStartAt(dayUtc, 19, 30, tunis))
    }

    @Test
    fun composeStartAt_earlyMorningStaysOnTheChosenDay() {
        val tunis = ZoneId.of("Africa/Tunis")
        val dayUtc = LocalDate.of(2026, 12, 17).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val expected = ZonedDateTime.of(2026, 12, 17, 0, 15, 0, 0, tunis).toInstant().toEpochMilli()
        assertEquals(expected, CreateEventRules.composeStartAt(dayUtc, 0, 15, tunis))
    }

    @Test
    fun durationParts_splitsHoursAndMinutes_andClampsNegatives() {
        assertEquals(1 to 5, CreateEventRules.durationParts(65))
        assertEquals(0 to 45, CreateEventRules.durationParts(45))
        assertEquals(2 to 0, CreateEventRules.durationParts(120))
        assertEquals(0 to 0, CreateEventRules.durationParts(-10))
    }
}
