package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarReminder
import com.danielealbano.androidremotecontrolmcp.services.contacts.int
import com.danielealbano.androidremotecontrolmcp.services.contacts.long
import com.danielealbano.androidremotecontrolmcp.services.contacts.string

/**
 * Reads events (plan 73): an event with its calendar, attendees and reminders; the detail of `get_calendar_event`; an
 * occurrence of a series; and a series' exceptions. A deleted row does not exist (R3). Selections are literals.
 */
internal class EventReader(
    private val platform: CalendarPlatform,
    private val calendars: CalendarList,
) {
    /** The event [eventId]; [CalendarError.NotFound] when there is none or it is deleted. */
    suspend fun load(eventId: Long): EventState {
        val row =
            platform
                .rows(CalendarQuery.Events(eventId), EVENT_COLUMNS)
                .firstOrNull { (it.long(Events.DELETED) ?: 0L) == 0L }
                ?: calendarFailure(CalendarError.NotFound(CalendarError.IdKind.EVENT))
        val calendar = calendars.state(row.long(Events.CALENDAR_ID) ?: 0L)
        return EventState(row, calendar, attendeesOf(eventId), remindersOf(eventId))
    }

    fun detail(state: EventState): CalendarEventDetail {
        val row = state.row
        val exception = state.kind == EventKind.EXCEPTION
        // A series shows its first occurrence; a single event or an exception its own span
        val series = state.kind == EventKind.SERIES
        val startMs = if (series) state.firstOccurrenceMs else state.startMs
        val endMs = if (series) startMs + state.durationMs else row.long(Events.DTEND)
        return CalendarEventDetail(
            eventId = state.id,
            calendarId = state.calendar.id,
            title = row.string(Events.TITLE),
            description = row.string(Events.DESCRIPTION),
            location = row.string(Events.EVENT_LOCATION),
            time = eventTimeOf(startMs, endMs ?: (startMs + state.durationMs), state.allDay),
            timeZone = row.string(Events.EVENT_TIMEZONE),
            recurrence = state.rrule,
            originalEventId = row.long(Events.ORIGINAL_ID).takeIf { exception },
            occurrenceId = row.long(Events.ORIGINAL_INSTANCE_TIME).takeIf { exception },
            status = state.status,
            availability = row.int(Events.AVAILABILITY),
            access = row.int(Events.ACCESS_LEVEL),
            organizer = row.string(Events.ORGANIZER),
            selfStatus = state.selfAttendee?.status,
            attendees = state.attendees,
            reminders = state.reminders,
        )
    }

    /** The occurrence of [seriesId] that starts at [beginMs] in Instances, or null. */
    suspend fun occurrence(
        seriesId: Long,
        beginMs: Long,
    ): OccurrenceSpan? =
        platform
            .rows(
                CalendarQuery.Instances(beginMs, beginMs),
                listOf(Instances.BEGIN, Instances.END),
                "${Instances.EVENT_ID}=$seriesId AND ${Instances.BEGIN}=$beginMs",
            ).firstOrNull()
            ?.let { OccurrenceSpan(it.long(Instances.BEGIN) ?: beginMs, it.long(Instances.END) ?: beginMs) }

    /** The exceptions of [seriesId] that are not deleted, found by `original_id` (R10). */
    suspend fun exceptionsOf(seriesId: Long): List<ExceptionRow> =
        platform
            .rows(
                CalendarQuery.Events(),
                listOf(Events._ID, Events.ORIGINAL_INSTANCE_TIME, Events.STATUS),
                "${Events.ORIGINAL_ID}=$seriesId AND ${Events.DELETED}=0",
            ).map { row ->
                ExceptionRow(
                    id = row.long(Events._ID) ?: 0L,
                    originalInstanceMs = row.long(Events.ORIGINAL_INSTANCE_TIME) ?: 0L,
                    cancelled = row.int(Events.STATUS) == Events.STATUS_CANCELED,
                )
            }

    private suspend fun attendeesOf(eventId: Long): List<CalendarAttendee> =
        platform
            .rows(
                CalendarQuery.Attendees(),
                ATTENDEE_COLUMNS,
                "${Attendees.EVENT_ID}=$eventId",
                "${Attendees._ID} ASC",
            ).map { row ->
                CalendarAttendee(
                    attendeeId = row.long(Attendees._ID) ?: 0L,
                    name = row.string(Attendees.ATTENDEE_NAME),
                    email = row.string(Attendees.ATTENDEE_EMAIL),
                    relationship = row.int(Attendees.ATTENDEE_RELATIONSHIP) ?: Attendees.RELATIONSHIP_NONE,
                    type = row.int(Attendees.ATTENDEE_TYPE) ?: Attendees.TYPE_NONE,
                    status = row.int(Attendees.ATTENDEE_STATUS) ?: Attendees.ATTENDEE_STATUS_NONE,
                )
            }

    private suspend fun remindersOf(eventId: Long): List<CalendarReminder> =
        platform
            .rows(
                CalendarQuery.Reminders(),
                REMINDER_COLUMNS,
                "${Reminders.EVENT_ID}=$eventId",
                "${Reminders._ID} ASC",
            ).map { row ->
                CalendarReminder(
                    reminderId = row.long(Reminders._ID) ?: 0L,
                    minutes = row.int(Reminders.MINUTES) ?: 0,
                    method = row.int(Reminders.METHOD) ?: Reminders.METHOD_DEFAULT,
                )
            }
}
