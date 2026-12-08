package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.RespondedEvent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("EventResponses")
class EventResponsesTest {
    private val logic = CalendarLogic()
    private val platform = logic.platform
    private val start = ms("2026-12-07T09:00+01:00")
    private val occurrence = start + DAY_MS
    private val declined = Attendees.ATTENDEE_STATUS_DECLINED

    /** A guest, then the calendar owner (e-mail in another case), invited. */
    private fun guests(eventId: Long) =
        listOf(
            attendeeRow(eventId * 10 + 1, eventId, "a@x.com"),
            attendeeRow(eventId * 10 + 2, eventId, "ME@example.COM", Attendees.ATTENDEE_STATUS_INVITED.toLong()),
        )

    private fun selfUpdate(attendeeId: Long) =
        CalendarWrite(
            CalendarWrite.Kind.UPDATE,
            CalendarQuery.Attendees(attendeeId),
            mapOf(Attendees.ATTENDEE_STATUS to declined),
            expectedCount = 1,
        )

    private suspend fun respond(target: EventTarget) = logic.responses.respond(target, declined) { true }

    @Test
    fun `rsvp`() =
        runTest {
            platform.calendar(calendarRow(1))
            platform.calendar(calendarRow(2, local = true))
            platform.calendar(calendarRow(3, access = Calendars.CAL_ACCESS_READ.toLong()))
            platform.calendar(calendarRow(4, access = Calendars.CAL_ACCESS_RESPOND.toLong()))
            platform.event(eventRow(5, start, dtend = start + HOUR_MS), guests(5))
            assertEquals(RespondedEvent(5, declined), respond(EventTarget(5)))
            assertEquals(listOf(selfUpdate(52)), logic.batch)

            platform.event(eventRow(6, start, dtend = start + HOUR_MS), listOf(attendeeRow(61, 6, "a@x.com")))
            failureOf<CalendarError.NotAttendee> { respond(EventTarget(6)) }
            platform.event(eventRow(30, start, calendarId = 3, dtend = start + HOUR_MS), guests(30))
            val readOnly = failureOf<CalendarError.ReadOnly> { respond(EventTarget(30)) }
            assertEquals(CalendarError.ReadOnlyKind.CALENDAR, readOnly.kind)
            platform.event(eventRow(40, start, calendarId = 4, dtend = start + HOUR_MS), guests(40))
            assertEquals(RespondedEvent(40, declined), respond(EventTarget(40)))
            assertSeries()
            assertLocal()
        }

    private suspend fun assertSeries() {
        // A series: all through the self row; this as an exception with only the self status changed
        val series = eventRow(7, start, duration = "P3600S", rrule = "FREQ=DAILY", syncId = "sid7")
        platform.event(series, guests(7), listOf(reminderRow(75, 7, 10)))
        platform.occurrences(7, listOf(occurrence to occurrence + HOUR_MS))
        assertEquals(RespondedEvent(7, declined), respond(EventTarget(7, EventScope.ALL)))
        assertEquals(listOf(selfUpdate(72)), platform.applied.last())
        assertEquals(RespondedEvent(901, declined), respond(EventTarget(7, EventScope.THIS, occurrence)))
        val exception =
            copiedRowValues() +
                mapOf(
                    Events.STATUS to Events.STATUS_CONFIRMED,
                    Events.DTSTART to occurrence,
                    Events.DTEND to occurrence + HOUR_MS,
                    Events.DURATION to null,
                    Events.ALL_DAY to 0,
                    Events.ORIGINAL_SYNC_ID to "sid7",
                    Events.ORIGINAL_INSTANCE_TIME to occurrence,
                    Events.ORIGINAL_ALL_DAY to 0,
                )
        val inserted = EventRef.Inserted(1)
        assertEquals(
            listOf(
                CalendarWrite(
                    CalendarWrite.Kind.ASSERT,
                    CalendarQuery.Events(),
                    selection = "original_id=7 AND originalInstanceTime=$occurrence AND deleted=0",
                    expectedCount = 0,
                ),
                CalendarWrite(CalendarWrite.Kind.INSERT, CalendarQuery.Events(), exception),
                attendeeWrite(inserted, "a@x.com", "Name 71", status = Attendees.ATTENDEE_STATUS_ACCEPTED),
                attendeeWrite(inserted, "ME@example.COM", "Name 72", status = declined),
                reminderWrite(inserted, 10),
            ),
            platform.applied.last(),
        )
    }

    private suspend fun assertLocal() {
        // LOCAL: the occurrence excluded, a single event with the response in its place
        val local = eventRow(8, start, calendarId = 2, duration = "P3600S", rrule = "FREQ=DAILY")
        platform.event(local, guests(8))
        platform.occurrences(8, listOf(occurrence to occurrence + HOUR_MS))
        assertEquals(RespondedEvent(902, declined), respond(EventTarget(8, EventScope.THIS, occurrence)))
        val excluded = platform.applied.last()
        assertEquals("20261208T080000Z", excluded[1].values[Events.EXDATE])
        assertEquals(CalendarQuery.Events(), excluded[2].target)
        assertEquals(null, excluded[2].values[Events.ORIGINAL_SYNC_ID])
        assertEquals(declined, excluded[4].values[Attendees.ATTENDEE_STATUS])

        assertEquals(
            "scope: this or all",
            invalidOf { respond(EventTarget(7, EventScope.THIS_AND_FOLLOWING, occurrence)) },
        )
        // A single event takes no scope at all
        val single = EventTarget(5, EventScope.THIS_AND_FOLLOWING)
        assertEquals("scope: only for repeating events", invalidOf { respond(single) })
        // A series without a scope names only the scopes an answer takes
        assertEquals("scope: required for a repeating event: this or all", invalidOf { respond(EventTarget(7)) })
        platform.assertIdTargetsOnly()
    }
}
