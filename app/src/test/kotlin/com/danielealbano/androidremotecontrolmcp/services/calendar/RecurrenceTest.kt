package com.danielealbano.androidremotecontrolmcp.services.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.ZoneId
import java.time.ZoneOffset

@DisplayName("Recurrence")
class RecurrenceTest {
    private fun refusal(block: () -> Unit): String = assertThrows<CalendarError.Invalid> { block() }.rule

    @Test
    fun `rule check`() {
        val lowercase = RecurrenceRule.parse("rrule:freq=weekly;byday=mo;", "recurrence")
        assertEquals("FREQ=WEEKLY;BYDAY=MO", lowercase.toString())
        listOf(
            "FREQ" to "each part must be KEY=VALUE",
            // The refusal never repeats the agent's text
            "FREQ=DAILY;FOO=1" to
                "unknown part, the parts are FREQ, UNTIL, COUNT, INTERVAL, BYSECOND, BYMINUTE, BYHOUR, BYDAY, " +
                "BYMONTHDAY, BYYEARDAY, BYWEEKNO, BYMONTH, BYSETPOS, WKST",
            "FREQ=DAILY;FREQ=WEEKLY" to "repeated part FREQ",
            "INTERVAL=2" to "FREQ must be one of SECONDLY, MINUTELY, HOURLY, DAILY, WEEKLY, MONTHLY, YEARLY",
            "FREQ=DAILY;COUNT=0" to "COUNT must be an integer of 1 or more",
            "FREQ=DAILY;INTERVAL=x" to "INTERVAL must be an integer of 1 or more",
            "FREQ=DAILY;COUNT=2;UNTIL=20261231" to "COUNT and UNTIL cannot both be set",
            "FREQ=DAILY;UNTIL=2026-12-31" to "UNTIL must be yyyyMMddTHHmmssZ or yyyyMMdd",
            "FREQ=DAILY\nFREQ=WEEKLY" to "one rule only",
        ).forEach { (rule, reason) ->
            assertEquals("not a valid RRULE ($reason)", refusal { RecurrenceRule.parse(rule, "recurrence") }, rule)
        }

        val timedUntil = RecurrenceRule.parse("FREQ=DAILY;UNTIL=20261231", "p")
        assertEquals(
            "not a valid RRULE (UNTIL must be yyyyMMddTHHmmssZ for a timed event)",
            refusal { requireUntilForm(timedUntil, false, "p") },
        )
        requireUntilForm(timedUntil, true, "p")
        val dateUntil = RecurrenceRule.parse("FREQ=DAILY;UNTIL=20261231T000000Z", "p")
        assertEquals(
            "not a valid RRULE (UNTIL must be yyyyMMdd for an all-day event)",
            refusal { requireUntilForm(dateUntil, true, "p") },
        )

        // 2026-12-07 is a Monday; Android always counts the start as an occurrence
        val zone = ZoneId.of("Europe/Zurich")
        val monday = ms("2026-12-07T10:00+01:00")
        requireStartDay(RecurrenceRule.parse("FREQ=WEEKLY;BYDAY=MO,WE", "p"), monday, zone, "p")
        assertEquals(
            "not a valid RRULE (BYDAY must include the start day)",
            refusal { requireStartDay(RecurrenceRule.parse("FREQ=WEEKLY;BYDAY=TU", "p"), monday, zone, "p") },
        )
        // Also when the start moves under an unchanged rule
        val tuesday = ms("2026-12-08T10:00+01:00")
        assertEquals(
            "not a valid RRULE (BYDAY must include the start day)",
            refusal { requireStartDay(RecurrenceRule.parse("FREQ=WEEKLY;BYDAY=MO", "p"), tuesday, zone, "p") },
        )
        assertEquals(
            "not a valid RRULE (BYMONTHDAY must include the start day)",
            refusal { requireStartDay(RecurrenceRule.parse("FREQ=MONTHLY;BYMONTHDAY=15", "p"), monday, zone, "p") },
        )
        requireStartDay(RecurrenceRule.parse("FREQ=MONTHLY;BYMONTHDAY=-1", "p"), monday, zone, "p")
    }

    @Test
    fun `cut and continue`() {
        val occurrence = ms("2026-12-10T09:00Z")
        val counted = storedRuleOf("FREQ=DAILY;COUNT=5;WKST=MO")
        assertEquals("FREQ=DAILY;UNTIL=20261210T085959Z;WKST=MO", cutRule(counted, occurrence, false).toString())
        assertEquals("FREQ=DAILY;UNTIL=20261209;WKST=MO", cutRule(counted, ms("2026-12-10T00:00Z"), true).toString())

        val hourLater = { value: Long -> value + 3_600_000L }
        val lastStart = ms("2026-12-12T09:00Z")
        assertEquals(
            "FREQ=DAILY;UNTIL=20261212T100000Z;WKST=MO",
            continuedRule(counted, lastStart, hourLater, false).toString(),
        )
        val until = storedRuleOf("FREQ=DAILY;UNTIL=20261231T090000Z")
        assertEquals("FREQ=DAILY;UNTIL=20261231T100000Z", continuedRule(until, null, hourLater, false).toString())
        val endless = storedRuleOf("FREQ=WEEKLY;BYDAY=MO")
        assertEquals(endless.toString(), continuedRule(endless, null, hourLater, false).toString())
        assertEquals("FREQ=DAILY;UNTIL=20261231T100000Z", shiftedRule(until, hourLater, false).toString())
        assertEquals("FREQ=DAILY;UNTIL=20261231", shiftedRule(until, { it }, true).toString())
    }

    @Test
    fun `exdate and rdate`() {
        val dates =
            recurrenceDatesOf("Europe/Zurich;20261210T100000,20261211T100000\n20261212T090000Z\n20261213\nBad;1\nx")
                .map { it.ms }
        assertEquals(
            listOf(
                ms("2026-12-10T10:00+01:00"),
                ms("2026-12-11T10:00+01:00"),
                ms("2026-12-12T09:00Z"),
                ms("2026-12-13T00:00Z"),
            ),
            dates,
        )
        val split = ms("2026-12-11T00:00Z")
        val (before, after) = recurrenceDatesOf("20261210T090000Z,20261212T090000Z").partition { it.ms < split }
        assertEquals("20261210T090000Z", recurrenceDatesText(before, false))
        assertEquals("20261212", recurrenceDatesText(after, true))
        assertEquals(null, recurrenceDatesText(emptyList(), false))
        assertEquals("20261210T090000Z", appendRecurrenceDate(null, ms("2026-12-10T09:00Z"), false))
        assertEquals("TZ;x\n20261210", appendRecurrenceDate("TZ;x", ms("2026-12-10T00:00Z"), true))

        // Wall clock: 10:00 in Zurich moved to 11:00 stays 11:00 across the DST change
        val zurich = ZoneId.of("Europe/Zurich")
        val shift = wallClockShift(ms("2027-03-20T10:00+01:00"), zurich, ms("2027-03-20T11:00+01:00"), zurich)
        assertEquals(ms("2027-04-03T11:00+02:00"), shift(ms("2027-04-03T10:00+02:00")))
        // To all-day: a timed value becomes the UTC midnight of its date
        val toDate = wallClockShift(ms("2026-12-10T10:00+01:00"), zurich, ms("2026-12-10T00:00Z"), ZoneOffset.UTC)
        assertEquals(ms("2026-12-12T00:00Z"), toDate(ms("2026-12-12T10:00+01:00")))
        assertEquals(ZoneOffset.UTC, zoneOf("Not/AZone"))
    }
}
