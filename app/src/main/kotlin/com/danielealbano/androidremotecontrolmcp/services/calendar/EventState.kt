package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarReminder
import com.danielealbano.androidremotecontrolmcp.services.contacts.int
import com.danielealbano.androidremotecontrolmcp.services.contacts.long
import com.danielealbano.androidremotecontrolmcp.services.contacts.string

/** A calendar row as the event logic needs it (plan 73 R3, R11). */
internal data class CalendarState(
    val id: Long,
    val accountName: String?,
    val local: Boolean,
    val accessLevel: Int?,
    val owner: String?,
    val allowedReminders: Set<Int>?,
    val allowedAvailability: Set<Int>?,
    val allowedAttendeeTypes: Set<Int>?,
    val maxReminders: Int?,
) {
    /** R3: event writes. */
    val writable: Boolean get() = local || (accessLevel ?: 0) >= Calendars.CAL_ACCESS_CONTRIBUTOR

    /** R3: `respond_to_calendar_event`. */
    val canRespond: Boolean get() = local || (accessLevel ?: 0) >= Calendars.CAL_ACCESS_RESPOND
}

/** R10: what an event row is. */
internal enum class EventKind { SINGLE, SERIES, EXCEPTION }

/** An event row with its calendar, attendees and reminders, read before a change. */
internal class EventState(
    val row: CalendarRow,
    val calendar: CalendarState,
    val attendees: List<CalendarAttendee>,
    val reminders: List<CalendarReminder>,
) {
    val id: Long get() = row.long(Events._ID) ?: 0L
    val startMs: Long get() = row.long(Events.DTSTART) ?: 0L
    val allDay: Boolean get() = (row.long(Events.ALL_DAY) ?: 0L) != 0L
    val zoneId: String get() = row.string(Events.EVENT_TIMEZONE) ?: UTC_ZONE_ID

    // An empty value is none, as the provider decides whether a row repeats (`isRecurrenceEvent`)
    val rrule: String? get() = row.string(Events.RRULE)?.takeIf { it.isNotEmpty() }
    val rdate: String? get() = row.string(Events.RDATE)?.takeIf { it.isNotEmpty() }
    val exrule: String? get() = row.string(Events.EXRULE)?.takeIf { it.isNotEmpty() }
    val exdate: String? get() = row.string(Events.EXDATE)?.takeIf { it.isNotEmpty() }
    val lastDateMs: Long? get() = row.long(Events.LAST_DATE)
    val syncId: String? get() = row.string(Events._SYNC_ID)?.takeIf { it.isNotEmpty() }
    val originalSyncId: String? get() = row.string(Events.ORIGINAL_SYNC_ID)?.takeIf { it.isNotEmpty() }
    val status: Int? get() = row.int(Events.STATUS)

    /** A series' time set as read: `DTSTART` and its length. */
    val seriesTime: StoredTime get() = StoredTime(startMs, startMs + durationMs, zoneId, allDay)

    /**
     * A series' first occurrence: `DTSTART` with an RRULE; without one, its earliest `RDATE` value, as Android counts
     * `DTSTART` only in an RRULE's expansion (`DTSTART` when no value parses).
     */
    val firstOccurrenceMs: Long
        get() = if (rrule != null) startMs else recurrenceDatesOf(rdate).minOfOrNull { it.ms } ?: startMs

    /** A single event's or exception's own span. */
    val ownTime: StoredTime
        get() = StoredTime(startMs, row.long(Events.DTEND) ?: (startMs + durationMs), zoneId, allDay)

    val kind: EventKind
        get() =
            when {
                row[Events.ORIGINAL_ID] != null || originalSyncId != null -> EventKind.EXCEPTION
                rrule != null || rdate != null -> EventKind.SERIES
                else -> EventKind.SINGLE
            }

    /** The event's length: `DURATION` for a series (one hour when it does not parse), else `DTEND` − `DTSTART`. */
    val durationMs: Long
        get() =
            durationMsOf(row.string(Events.DURATION))
                ?: row.long(Events.DTEND)?.let { it - startMs }
                ?: DEFAULT_DURATION_MS

    /** The calendar owner's attendee row: its e-mail equals the owner account, ignoring case (R12). */
    val selfAttendee: CalendarAttendee?
        get() = calendar.owner?.let { owner -> attendees.firstOrNull { it.email.equals(owner, ignoreCase = true) } }

    private companion object {
        const val DEFAULT_DURATION_MS = 3_600_000L
    }
}

/** An occurrence of a series in Instances: its original start ([beginMs]) and end. */
internal data class OccurrenceSpan(
    val beginMs: Long,
    val endMs: Long,
)

/** An exception row of a series: its id, the occurrence it replaces, and whether it cancels that occurrence. */
internal data class ExceptionRow(
    val id: Long,
    val originalInstanceMs: Long,
    val cancelled: Boolean,
)
