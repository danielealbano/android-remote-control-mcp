package com.danielealbano.androidremotecontrolmcp.services.calendar

import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

@DisplayName("EventTimes")
class EventTimesTest {
    private fun ms(text: String) = OffsetDateTime.parse(text).toInstant().toEpochMilli()

    @Test
    fun `timed and all-day`() {
        val input = EventTimeInput.Timed(ms("2026-12-09T10:00+01:00"), ms("2026-12-09T11:00+01:00"), "Europe/Zurich")
        val timed = storedTimeOf(input)
        assertEquals(StoredTime(ms("2026-12-09T09:00Z"), ms("2026-12-09T10:00Z"), "Europe/Zurich", false), timed)
        assertEquals(EventTime.Timed(timed.startMs, timed.endMs), eventTimeOf(timed.startMs, timed.endMs, false))

        // The dates are the same whatever zone the phone is in: no shift east or west of UTC
        val allDay = storedTimeOf(EventTimeInput.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10)))
        assertEquals(StoredTime(ms("2026-12-09T00:00Z"), ms("2026-12-11T00:00Z"), UTC_ZONE_ID, true), allDay)
        assertEquals(
            EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10)),
            eventTimeOf(allDay.startMs, allDay.endMs, true),
        )
        // A zero-length all-day row is still its start date
        assertEquals(
            EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)),
            eventTimeOf(allDay.startMs, allDay.startMs, true),
        )
        assertEquals("20261209T090000Z", utcDateTimeText(timed.startMs))
        assertEquals("20261209", compactDateText(LocalDate.of(2026, 12, 9)))
    }

    @Test
    fun `durations and overlap`() {
        assertEquals(3_600_000L, durationMsOf("P3600S"))
        assertEquals(3_600_000L, durationMsOf("PT1H"))
        assertEquals(86_400_000L, durationMsOf("P1D"))
        assertEquals(604_800_000L, durationMsOf("P1W"))
        assertEquals(5_400_000L, durationMsOf("+PT1H30M"))
        assertEquals(-60_000L, durationMsOf("-PT1M"))
        listOf("", "1H", "PT1X", "pt1h", null).forEach { assertNull(durationMsOf(it), it) }
        assertEquals("P3600S", durationTextOf(3_600_000L, false))
        assertEquals("P2D", durationTextOf(2 * 86_400_000L, true))
        assertEquals("P1D", durationTextOf(0L, true))

        // A day in a zone east of UTC: the window covers its local dates only
        val zone = ZoneId.of("Asia/Tokyo")
        val from = ms("2026-12-10T00:00+09:00")
        val to = ms("2026-12-11T00:00+09:00")
        val day = { date: LocalDate -> EventTime.AllDay(date, date) }
        assertTrue(allDayOverlaps(day(LocalDate.of(2026, 12, 10)), from, to, zone))
        assertFalse(allDayOverlaps(day(LocalDate.of(2026, 12, 9)), from, to, zone))
        assertFalse(allDayOverlaps(day(LocalDate.of(2026, 12, 11)), from, to, zone))
        val week = EventTime.AllDay(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 12))
        assertTrue(allDayOverlaps(week, from, to, zone))
    }
}
