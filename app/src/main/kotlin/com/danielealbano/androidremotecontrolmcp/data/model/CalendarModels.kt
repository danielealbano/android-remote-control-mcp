package com.danielealbano.androidremotecontrolmcp.data.model

import java.time.LocalDate

/** A calendar as `list_calendars` returns it (plan 73 R3). [color] is ARGB. */
data class CalendarInfo(
    val calendarId: Long,
    val displayName: String?,
    val accountName: String?,
    val accountType: String?,
    val local: Boolean,
    val writable: Boolean,
    val visible: Boolean,
    val primary: Boolean,
    val color: Int?,
)

/** A change to a calendar: each value is set when not null. */
data class CalendarUpdate(
    val displayName: String? = null,
    val color: Int? = null,
    val visible: Boolean? = null,
)

/** When an event or occurrence takes place: a timed span, or all-day dates (both inclusive). */
sealed interface EventTime {
    data class Timed(
        val startMs: Long,
        val endMs: Long,
    ) : EventTime

    data class AllDay(
        val startDate: LocalDate,
        val endDate: LocalDate,
    ) : EventTime
}

/** A time to write (plan 73 R8): a timed span in the IANA zone [zoneId], or all-day dates (both inclusive). */
sealed interface EventTimeInput {
    data class Timed(
        val startMs: Long,
        val endMs: Long,
        val zoneId: String,
    ) : EventTimeInput

    data class AllDay(
        val startDate: LocalDate,
        val endDate: LocalDate,
    ) : EventTimeInput
}

/** What `search_calendar_events` looks for; [zoneId] is the phone's zone, which all-day dates are compared in. */
data class CalendarSearchFilter(
    val fromMs: Long,
    val toMs: Long,
    val query: String?,
    val calendarIds: List<Long>,
    val includeHidden: Boolean,
    val zoneId: String,
)

/** One occurrence found by a search; [occurrenceId] is its original start (null for a single event). */
data class CalendarOccurrence(
    val eventId: Long,
    val occurrenceId: Long?,
    val calendarId: Long,
    val title: String?,
    val location: String?,
    val time: EventTime,
    val repeating: Boolean,
    val status: Int?,
)

data class CalendarSearchPage(
    val occurrences: List<CalendarOccurrence>,
    val total: Int,
    val offset: Int,
    val hasMore: Boolean,
)

/** An attendee row; the codes are the `CalendarContract.Attendees` ones. */
data class CalendarAttendee(
    val attendeeId: Long,
    val name: String?,
    val email: String?,
    val relationship: Int,
    val type: Int,
    val status: Int,
)

/** A reminder row; [method] is a `CalendarContract.Reminders` method code. */
data class CalendarReminder(
    val reminderId: Long,
    val minutes: Int,
    val method: Int,
)

/**
 * An event as `get_calendar_event` returns it. For a series, [time] is the series start (`DTSTART` and its length),
 * which need not be an occurrence. [originalEventId] and [occurrenceId] are set for an exception only; [selfStatus] is
 * the status of the calendar owner's attendee row.
 */
data class CalendarEventDetail(
    val eventId: Long,
    val calendarId: Long,
    val title: String?,
    val description: String?,
    val location: String?,
    val time: EventTime,
    val timeZone: String?,
    val recurrence: String?,
    val originalEventId: Long?,
    val occurrenceId: Long?,
    val status: Int?,
    val availability: Int?,
    val access: Int?,
    val organizer: String?,
    val selfStatus: Int?,
    val attendees: List<CalendarAttendee>,
    val reminders: List<CalendarReminder>,
)

/** An attendee to add; [type] is a `CalendarContract.Attendees` type code. */
data class AttendeeInput(
    val email: String,
    val name: String?,
    val type: Int,
)

/** A reminder to add; [method] is a `CalendarContract.Reminders` method code. */
data class ReminderInput(
    val minutes: Int,
    val method: Int,
)

/** The fields of `create_calendar_event`; codes are the `CalendarContract.Events` ones. */
data class EventCreateRequest(
    val calendarId: Long,
    val title: String,
    val time: EventTimeInput,
    val description: String? = null,
    val location: String? = null,
    val recurrence: String? = null,
    val availability: Int? = null,
    val access: Int? = null,
    val attendees: List<AttendeeInput> = emptyList(),
    val reminders: List<ReminderInput> = emptyList(),
)

/** One `update_calendar_event` operation (one subclass per `op`). */
sealed interface EventOperation {
    data class SetTitle(
        val title: String,
    ) : EventOperation

    data class SetDescription(
        val text: String,
    ) : EventOperation

    data class SetLocation(
        val text: String,
    ) : EventOperation

    data class SetTime(
        val time: EventTimeInput,
    ) : EventOperation

    /** [rule] null stops the repeating. */
    data class SetRecurrence(
        val rule: String?,
    ) : EventOperation

    data class SetAvailability(
        val availability: Int,
    ) : EventOperation

    data class SetAccess(
        val access: Int,
    ) : EventOperation

    data class AddAttendee(
        val attendee: AttendeeInput,
    ) : EventOperation

    data class RemoveAttendee(
        val attendeeId: Long,
    ) : EventOperation

    data class AddReminder(
        val reminder: ReminderInput,
    ) : EventOperation

    data class RemoveReminder(
        val reminderId: Long,
    ) : EventOperation
}

/** Which occurrences of a repeating event a change covers (plan 73 R10). */
enum class EventScope {
    THIS,
    THIS_AND_FOLLOWING,
    ALL,
}

/** The event a change targets: [scope] and [occurrenceId] only for a series (plan 73 R10). */
data class EventTarget(
    val eventId: Long,
    val scope: EventScope? = null,
    val occurrenceId: Long? = null,
)

/** The row an update wrote, and the ids of the attendees and reminders it added, in operation order. */
data class UpdatedEvent(
    val eventId: Long,
    val addedAttendeeIds: List<Long>,
    val addedReminderIds: List<Long>,
)

/** The event a delete removed or cut, and the occurrence when only one was deleted. */
data class DeletedEvent(
    val deletedEventId: Long,
    val occurrenceId: Long?,
)

/** The row whose self status a response changed, and the `Attendees` status code written. */
data class RespondedEvent(
    val eventId: Long,
    val response: Int,
)
