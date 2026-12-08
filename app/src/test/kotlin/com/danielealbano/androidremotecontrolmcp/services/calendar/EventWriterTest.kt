package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.EventCreateRequest
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.LocalDate

@DisplayName("EventWriter")
class EventWriterTest {
    private val logic = CalendarLogic()
    private val platform = logic.platform
    private val writer = logic.writer

    // A Tuesday
    private val start = ms("2026-12-08T10:00+01:00")
    private val request =
        EventCreateRequest(
            calendarId = 1,
            title = "Review",
            time = EventTimeInput.Timed(start, start + HOUR_MS, ZURICH),
            description = "Agenda",
            location = "Room 2",
            availability = Events.AVAILABILITY_FREE,
            access = Events.ACCESS_PRIVATE,
            attendees = listOf(AttendeeInput("a@x.com", "Ann", Attendees.TYPE_OPTIONAL)),
            reminders = listOf(ReminderInput(10, Reminders.METHOD_ALERT)),
        )
    private val inserted = EventRef.Inserted(0)

    @BeforeEach
    fun setUp() {
        platform.calendar(calendarRow(1))
        platform.calendar(calendarRow(2, local = true, owner = "Phone"))
        platform.calendar(calendarRow(3, access = Calendars.CAL_ACCESS_READ.toLong()))
        platform.calendar(
            calendarRow(4, allowedReminders = "1,2", maxReminders = 1) +
                mapOf(Calendars.ALLOWED_AVAILABILITY to "0,1", Calendars.ALLOWED_ATTENDEE_TYPES to "1,2"),
        )
    }

    private suspend fun create(request: EventCreateRequest) = writer.create(request) { true }

    @Test
    fun `create`() =
        runTest {
            assertEquals(CALENDAR_INSERTED_ID_BASE, create(request))
            val values =
                mapOf(
                    Events.DTSTART to start,
                    Events.DTEND to start + HOUR_MS,
                    Events.DURATION to null,
                    Events.EVENT_TIMEZONE to ZURICH,
                    Events.ALL_DAY to 0,
                    Events.CALENDAR_ID to 1L,
                    Events.TITLE to "Review",
                    Events.DESCRIPTION to "Agenda",
                    Events.EVENT_LOCATION to "Room 2",
                    Events.HAS_ATTENDEE_DATA to 1,
                    Events.STATUS to Events.STATUS_CONFIRMED,
                    Events.AVAILABILITY to Events.AVAILABILITY_FREE,
                    Events.ACCESS_LEVEL to Events.ACCESS_PRIVATE,
                )
            val organizer =
                attendeeWrite(
                    inserted,
                    OWNER,
                    null,
                    Attendees.RELATIONSHIP_ORGANIZER,
                    Attendees.ATTENDEE_STATUS_ACCEPTED,
                )
            assertEquals(
                listOf(
                    CalendarWrite(CalendarWrite.Kind.INSERT, CalendarQuery.Events(), values),
                    attendeeWrite(inserted, "a@x.com", "Ann", type = Attendees.TYPE_OPTIONAL),
                    organizer,
                    reminderWrite(inserted, 10),
                ),
                logic.batch,
            )

            // All-day and repeating, on a LOCAL calendar: no organizer row
            val dates = EventTimeInput.AllDay(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 9))
            val attendee = AttendeeInput("a@x.com", null, Attendees.TYPE_REQUIRED)
            val rule = "rrule:freq=weekly;byday=tu;until=20270105"
            create(EventCreateRequest(2, "Trip", dates, recurrence = rule, attendees = listOf(attendee)))
            val allDayValues =
                mapOf(
                    Events.DTSTART to ms("2026-12-08T00:00Z"),
                    Events.DTEND to null,
                    Events.DURATION to "P2D",
                    Events.EVENT_TIMEZONE to "UTC",
                    Events.ALL_DAY to 1,
                    Events.RRULE to "FREQ=WEEKLY;BYDAY=TU;UNTIL=20270105",
                    Events.RDATE to null,
                    Events.EXRULE to null,
                    Events.EXDATE to null,
                    Events.CALENDAR_ID to 2L,
                    Events.TITLE to "Trip",
                    Events.DESCRIPTION to null,
                    Events.EVENT_LOCATION to null,
                    Events.HAS_ATTENDEE_DATA to 1,
                    Events.STATUS to Events.STATUS_CONFIRMED,
                )
            assertEquals(
                listOf(
                    CalendarWrite(CalendarWrite.Kind.INSERT, CalendarQuery.Events(), allDayValues),
                    attendeeWrite(inserted, "a@x.com", null),
                ),
                platform.applied.last(),
            )

            // A timed series stores DURATION; the owner listed among the attendees, or no attendees: no organizer row
            val owner = attendee.copy(email = "ME@example.com")
            create(request.copy(recurrence = "FREQ=WEEKLY;BYDAY=TU", attendees = listOf(owner)))
            val repeating = platform.applied.last()
            assertEquals("P3600S", repeating[0].values[Events.DURATION])
            assertEquals(null, repeating[0].values.getValue(Events.DTEND))
            assertEquals(listOf("ME@example.com"), repeating.mapNotNull { it.values[Attendees.ATTENDEE_EMAIL] })
            create(request.copy(attendees = emptyList(), reminders = emptyList()))
            assertEquals(1, platform.applied.last().size)

            val batches = platform.applied.size
            val restricted =
                request.copy(calendarId = 4, availability = null, attendees = emptyList(), reminders = emptyList())
            val notAllowed = "not allowed by this calendar"
            assertEquals(
                "reminders[0].method: $notAllowed",
                invalidOf { create(restricted.copy(reminders = listOf(ReminderInput(10, Reminders.METHOD_SMS)))) },
            )
            assertEquals(
                "reminders: $notAllowed",
                invalidOf { create(restricted.copy(reminders = listOf(ReminderInput(10, 1), ReminderInput(5, 1)))) },
            )
            assertEquals(
                "availability: $notAllowed",
                invalidOf { create(restricted.copy(availability = Events.AVAILABILITY_TENTATIVE)) },
            )
            assertEquals(
                "attendees[0].type: $notAllowed",
                invalidOf {
                    create(restricted.copy(attendees = listOf(attendee.copy(type = Attendees.TYPE_RESOURCE))))
                },
            )
            assertEquals(
                "attendees[1].email: already an attendee",
                invalidOf { create(request.copy(attendees = listOf(attendee, attendee.copy(email = "A@X.com")))) },
            )
            assertEquals(
                "recurrence: not a valid RRULE (UNTIL must be yyyyMMddTHHmmssZ for a timed event)",
                invalidOf { create(request.copy(recurrence = "FREQ=DAILY;UNTIL=20270105")) },
            )
            assertEquals(
                "recurrence: not a valid RRULE (BYDAY must include the start day)",
                invalidOf { create(request.copy(recurrence = "FREQ=WEEKLY;BYDAY=MO")) },
            )
            val readOnly = failureOf<CalendarError.ReadOnly> { create(request.copy(calendarId = 3)) }
            assertEquals(CalendarError.ReadOnlyKind.CALENDAR, readOnly.kind)
            val unknown = failureOf<CalendarError.NotFound> { create(request.copy(calendarId = 9)) }
            assertEquals(CalendarError.IdKind.CALENDAR, unknown.kind)
            assertEquals(batches, platform.applied.size)
            platform.assertIdTargetsOnly()
        }
}
