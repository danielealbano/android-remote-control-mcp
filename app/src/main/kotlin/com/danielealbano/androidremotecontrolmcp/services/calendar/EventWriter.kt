package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events
import com.danielealbano.androidremotecontrolmcp.data.model.EventCreateRequest

/**
 * `create_calendar_event` (plan 73): ONE batch inserting the event, its attendees (and the organizer row, R11) and its
 * reminders, linked by back-references. Every new event gets `HAS_ATTENDEE_DATA` 1 and `STATUS_CONFIRMED`.
 */
internal class EventWriter(
    private val platform: CalendarPlatform,
    private val calendars: CalendarList,
) {
    suspend fun create(
        request: EventCreateRequest,
        markStarted: () -> Boolean,
    ): Long {
        val calendar = calendars.state(request.calendarId)
        if (!calendar.writable) calendarFailure(CalendarError.ReadOnly(CalendarError.ReadOnlyKind.CALENDAR))
        val time = storedTimeOf(request.time)
        val rule = request.recurrence?.let { checkedRule(it, time) }
        checkAllowed(request, calendar)
        val timeValues =
            if (rule == null) singleTimeValues(time) else seriesTimeValues(time, rule.toString(), null, null, null)
        val values =
            timeValues +
                mapOf(
                    Events.CALENDAR_ID to calendar.id,
                    Events.TITLE to request.title,
                    Events.DESCRIPTION to request.description,
                    Events.EVENT_LOCATION to request.location,
                    Events.HAS_ATTENDEE_DATA to 1,
                    Events.STATUS to Events.STATUS_CONFIRMED,
                ) + optional(Events.AVAILABILITY, request.availability) + optional(Events.ACCESS_LEVEL, request.access)
        val plan = WritePlan()
        val eventIndex = plan.add(eventInsert(values))
        RelatedRows.forNew(calendar, request.attendees, request.reminders, eventIndex, plan)
        return platform.applyOnce(plan.writes, markStarted) { ids -> ids[eventIndex] ?: 0L }
    }

    /** R9 for a new series: the grammar, `UNTIL`'s form and the start day. */
    private fun checkedRule(
        text: String,
        time: StoredTime,
    ): RecurrenceRule {
        val rule = RecurrenceRule.parse(text, RECURRENCE)
        requireUntilForm(rule, time.allDay, RECURRENCE)
        requireStartDay(rule, time.startMs, zoneOf(time.zoneId), RECURRENCE)
        return rule
    }

    /** R11: duplicate e-mails and the calendar's allowed values. */
    private fun checkAllowed(
        request: EventCreateRequest,
        calendar: CalendarState,
    ) {
        request.availability?.let { EventChanges.requireAllowed(calendar.allowedAvailability, it, "availability") }
        val emails = mutableSetOf<String>()
        request.attendees.forEachIndexed { index, attendee ->
            if (!emails.add(attendee.email.lowercase())) {
                calendarInvalid("attendees[$index].email", RelatedRows.ALREADY_AN_ATTENDEE)
            }
            EventChanges.requireAllowed(calendar.allowedAttendeeTypes, attendee.type, "attendees[$index].type")
        }
        request.reminders.forEachIndexed { index, reminder ->
            EventChanges.requireAllowed(calendar.allowedReminders, reminder.method, "reminders[$index].method")
        }
        val max = calendar.maxReminders
        if (max != null && request.reminders.size > max) calendarInvalid("reminders", EventChanges.NOT_ALLOWED)
    }

    private fun optional(
        column: String,
        value: Int?,
    ): Map<String, Any?> = if (value == null) emptyMap() else mapOf(column to value)

    private companion object {
        const val RECURRENCE = "recurrence"
    }
}
