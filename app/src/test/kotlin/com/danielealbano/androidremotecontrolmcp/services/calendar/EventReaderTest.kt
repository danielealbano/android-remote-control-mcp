package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarReminder
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.LocalDate

@DisplayName("EventReader")
class EventReaderTest {
    private val logic = CalendarLogic()
    private val platform = logic.platform
    private val reader = logic.reader
    private val start = ms("2026-12-08T09:00+01:00")

    @Test
    fun `detail`() =
        runTest {
            platform.calendar(calendarRow(1))
            val self =
                attendeeRow(
                    31,
                    5,
                    "me@example.com",
                    Attendees.ATTENDEE_STATUS_TENTATIVE.toLong(),
                    Attendees.RELATIONSHIP_ORGANIZER.toLong(),
                )
            val noCodes =
                mapOf(
                    Attendees._ID to 32L,
                    Attendees.EVENT_ID to 5L,
                    Attendees.ATTENDEE_NAME to null,
                    Attendees.ATTENDEE_EMAIL to "a@x.com",
                    Attendees.ATTENDEE_RELATIONSHIP to null,
                    Attendees.ATTENDEE_TYPE to null,
                    Attendees.ATTENDEE_STATUS to null,
                )
            val noMethod =
                mapOf(Reminders._ID to 42L, Reminders.EVENT_ID to 5L, Reminders.MINUTES to 0L, Reminders.METHOD to null)
            val single =
                eventRow(5, start, dtend = start + HOUR_MS, status = Events.STATUS_TENTATIVE.toLong()) +
                    mapOf(Events.AVAILABILITY to Events.AVAILABILITY_FREE.toLong(), Events.ACCESS_LEVEL to 2L)
            platform.event(single, listOf(self, noCodes), listOf(reminderRow(41, 5, 15), noMethod))
            assertSingle()
            assertSeries()
            assertExceptions()
            assertAllDayAndMissing()
        }

    private suspend fun assertSingle() {
        val state = reader.load(5)
        assertEquals(EventKind.SINGLE, state.kind)
        val expected =
            CalendarEventDetail(
                eventId = 5,
                calendarId = 1,
                title = "Standup",
                description = "Notes",
                location = "Room 1",
                time = EventTime.Timed(start, start + HOUR_MS),
                timeZone = ZURICH,
                recurrence = null,
                originalEventId = null,
                occurrenceId = null,
                status = Events.STATUS_TENTATIVE,
                availability = Events.AVAILABILITY_FREE,
                access = Events.ACCESS_PRIVATE,
                organizer = OWNER,
                selfStatus = Attendees.ATTENDEE_STATUS_TENTATIVE,
                attendees =
                    listOf(
                        CalendarAttendee(
                            31,
                            "Name 31",
                            "me@example.com",
                            Attendees.RELATIONSHIP_ORGANIZER,
                            Attendees.TYPE_REQUIRED,
                            Attendees.ATTENDEE_STATUS_TENTATIVE,
                        ),
                        CalendarAttendee(
                            32,
                            null,
                            "a@x.com",
                            Attendees.RELATIONSHIP_NONE,
                            Attendees.TYPE_NONE,
                            Attendees.ATTENDEE_STATUS_NONE,
                        ),
                    ),
                reminders =
                    listOf(
                        CalendarReminder(41, 15, Reminders.METHOD_ALERT),
                        CalendarReminder(42, 0, Reminders.METHOD_DEFAULT),
                    ),
            )
        assertEquals(expected, reader.detail(state))
        val attendees = platform.queries.single { it.target == CalendarQuery.Attendees() }
        assertEquals("event_id=5", attendees.selection)
        assertEquals("_id ASC", attendees.sortOrder)
    }

    private suspend fun assertSeries() {
        // A series: its first occurrence from DURATION, its rule; also a series of RDATE values only
        platform.event(eventRow(6, start, duration = "PT1H30M", rrule = "FREQ=DAILY"))
        val series = reader.load(6)
        assertEquals(EventKind.SERIES, series.kind)
        val seriesDetail = reader.detail(series)
        assertEquals(EventTime.Timed(start, start + 90 * 60_000L), seriesDetail.time)
        assertEquals("FREQ=DAILY", seriesDetail.recurrence)
        assertNull(seriesDetail.selfStatus)
        platform.event(eventRow(7, start, duration = "P3600S", rdate = "20261210T080000Z"))
        assertEquals(EventKind.SERIES, reader.load(7).kind)
        // Without an RRULE its first occurrence is its first RDATE value, not DTSTART
        val firstValue = EventTime.Timed(ms("2026-12-10T08:00Z"), ms("2026-12-10T09:00Z"))
        assertEquals(firstValue, reader.detail(reader.load(7)).time)
        // An empty RRULE, RDATE or original sync id is none, as for the provider
        platform.event(eventRow(14, start, dtend = start + HOUR_MS, rrule = ""))
        assertEquals(EventKind.SINGLE, reader.load(14).kind)
        platform.event(eventRow(15, start, dtend = start + HOUR_MS, rdate = ""))
        assertEquals(EventKind.SINGLE, reader.load(15).kind)
        platform.event(eventRow(16, start, dtend = start + HOUR_MS, originalSyncId = ""))
        assertEquals(EventKind.SINGLE, reader.load(16).kind)
    }

    private suspend fun assertExceptions() {
        // Exceptions, by ORIGINAL_ID or ORIGINAL_SYNC_ID alone
        val moved =
            eventRow(
                8,
                start + HOUR_MS,
                dtend = start + 2 * HOUR_MS,
                originalId = 6,
                originalSyncId = "sid6",
                originalInstanceTime = start + DAY_MS,
            )
        platform.event(moved)
        val exception = reader.detail(reader.load(8))
        assertEquals(EventTime.Timed(start + HOUR_MS, start + 2 * HOUR_MS), exception.time)
        assertEquals(6L, exception.originalEventId)
        assertEquals(start + DAY_MS, exception.occurrenceId)
        val unlinked =
            eventRow(9, start, dtend = start + HOUR_MS, originalSyncId = "sid6", originalInstanceTime = start)
        platform.event(unlinked)
        val bySyncId = reader.load(9)
        assertEquals(EventKind.EXCEPTION, bySyncId.kind)
        assertNull(reader.detail(bySyncId).originalEventId)
        assertEquals(start, reader.detail(bySyncId).occurrenceId)
    }

    private suspend fun assertAllDayAndMissing() {
        val allDay =
            eventRow(10, ms("2026-12-08T00:00Z"), dtend = ms("2026-12-10T00:00Z"), allDay = 1, zone = "UTC")
        platform.event(allDay)
        val dates = EventTime.AllDay(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 9))
        assertEquals(dates, reader.detail(reader.load(10)).time)

        assertEquals(CalendarError.IdKind.EVENT, failureOf<CalendarError.NotFound> { reader.load(99) }.kind)
        platform.event(eventRow(11, start, dtend = start + HOUR_MS, deleted = 1))
        assertEquals(CalendarError.IdKind.EVENT, failureOf<CalendarError.NotFound> { reader.load(11) }.kind)
        platform.event(eventRow(12, start, calendarId = 4, dtend = start + HOUR_MS))
        assertEquals(CalendarError.IdKind.CALENDAR, failureOf<CalendarError.NotFound> { reader.load(12) }.kind)
    }
}
