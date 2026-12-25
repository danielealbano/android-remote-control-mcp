package com.danielealbano.androidremotecontrolmcp.mcp.tools

internal object CalendarToolNames {
    const val LIST_CALENDARS = "list_calendars"
    const val CREATE_CALENDAR = "create_calendar"
    const val UPDATE_CALENDAR = "update_calendar"
    const val DELETE_CALENDAR = "delete_calendar"
    const val SEARCH = "search_calendar_events"
    const val GET = "get_calendar_event"
    const val CREATE = "create_calendar_event"
    const val UPDATE = "update_calendar_event"
    const val DELETE = "delete_calendar_event"
    const val RESPOND = "respond_to_calendar_event"
}

/** The R8 times of `create_calendar_event` and `set_time`. */
private const val CALENDAR_TIMES =
    "'start' and 'end' (ISO-8601 date-times with offset) with 'time_zone' (an IANA id, default the phone's), or " +
        "'all_day': true with 'start_date' and 'end_date' (YYYY-MM-DD, inclusive, default start_date)"

/** R10: the scope rule and where `occurrence_id` comes from; [update] adds when `all` needs one. */
private fun scopeSentence(
    prefix: String,
    update: Boolean = false,
): String {
    val all =
        if (update) ", and all needs one with set_time or set_recurrence null (the occurrence they refer to)" else ""
    return "For a repeating event 'scope' is required: this (one occurrence), this_and_following (that occurrence " +
        "and the later ones) or all; this and this_and_following need 'occurrence_id'$all. occurrence_id comes " +
        "from ${prefix}${CalendarToolNames.SEARCH}. A single event, or a changed occurrence (its own event_id), " +
        "takes no scope."
}

/** The descriptions of the calendar tools (plan 73); `prefix` is the tool name prefix. */
internal object CalendarToolDescriptions {
    fun listCalendars(): String =
        "Lists the calendars: calendar_id, display_name, account_name, account_type, local (a calendar on the " +
            "phone only), writable (events can be created and changed in it: a local calendar, or one the account " +
            "lets you edit), visible, primary and color (#RRGGBB). Only local calendars can be renamed, recolored " +
            "or deleted. 'include_hidden': true also lists the calendars that are not visible."

    fun createCalendar(): String =
        "Creates a local calendar, on the phone only, named 'display_name', with 'color' (#RRGGBB, optional). " +
            "Returns calendar_id. $CONTACT_CLEAR_TEXT_SENTENCE $CONTACT_KEY_SENTENCE"

    fun updateCalendar(): String =
        "Changes a calendar: 'display_name' and 'color' (#RRGGBB) of a local calendar, 'visible' of any calendar; " +
            "at least one of them. Returns calendar_id. $CONTACT_CLEAR_TEXT_SENTENCE"

    fun deleteCalendar(): String =
        "Deletes a local calendar with all its events. Returns deleted_calendar_id. $CONTACT_CONFIRM_SENTENCE " +
            CONTACT_CLEAR_TEXT_SENTENCE

    fun search(): String =
        "Finds the event occurrences from 'from' (default now) to 'to' (default 7 days later, at most the " +
            "calendar search window limit later), ISO-8601 date-times with offset, whose title, description, " +
            "location or guests match " +
            "'query' (missing or blank: every event). 'calendar_ids' limits the calendars; hidden calendars only " +
            "with 'include_hidden_calendars': true. Sorted by start; 'limit' 1 up to the page size limit set in the " +
            "app (default 50), 'offset' from " +
            "0. Returns events (event_id, occurrence_id, calendar_id, title, location, all_day, start and end, or " +
            "start_date and end_date (inclusive) for an all-day event, repeating and status), total, offset and " +
            "has_more. occurrence_id names one occurrence of a repeating event; it is null for a single event."

    fun get(): String =
        "Returns an event: event_id, calendar_id, title, description, location, all_day, start and end (or " +
            "start_date and end_date, inclusive) and time_zone, recurrence (the RRULE of a repeating event, whose " +
            "times are the series start's), original_event_id and occurrence_id (for a changed occurrence of a " +
            "repeating event), status, availability, access, organizer, self_status (your answer), attendees " +
            "(attendee_id, name, email, relationship, type, status) and reminders (reminder_id, minutes, method)."

    fun create(prefix: String): String =
        "Creates an event titled 'title' in 'calendar_id' (a writable calendar of " +
            "${prefix}${CalendarToolNames.LIST_CALENDARS}). Times: $CALENDAR_TIMES. Optional: description, " +
            "location, recurrence (an RRULE, for example FREQ=WEEKLY;BYDAY=MO), availability (busy, free, " +
            "tentative), access (default, confidential, private, public), attendees (email, name, type: required, " +
            "optional or resource) and reminders (minutes, method: alert, email, sms or alarm). Returns event_id. " +
            "$CONTACT_CLEAR_TEXT_SENTENCE $CONTACT_KEY_SENTENCE"

    fun update(prefix: String): String =
        "Changes an event with 'operations', applied together or not at all. Each operation has its kind in 'op' " +
            "and its fields beside it: set_title (title), set_description and set_location (text; empty removes " +
            "it), set_time ($CALENDAR_TIMES), set_recurrence (recurrence: an RRULE, or null to stop repeating), " +
            "set_availability (availability), set_access (access), add_attendee (email, name, type), " +
            "remove_attendee (attendee_id), add_reminder (minutes, method) and remove_reminder (reminder_id), with " +
            "the values of ${prefix}${CalendarToolNames.CREATE}. ${scopeSentence(prefix, update = true)} set_time " +
            "gives the new times of the occurrence the scope starts from. attendee_id and reminder_id come from " +
            "${prefix}${CalendarToolNames.GET}. Returns event_id (the event written: the event itself, or the new " +
            "event holding the change), added_attendee_ids and added_reminder_ids (in operation order). " +
            "$CONTACT_CLEAR_TEXT_SENTENCE $CONTACT_KEY_SENTENCE"

    fun delete(prefix: String): String =
        "Deletes an event. ${scopeSentence(prefix)} Returns deleted_event_id, and occurrence_id when one " +
            "occurrence was deleted. $CONTACT_CONFIRM_SENTENCE $CONTACT_CLEAR_TEXT_SENTENCE"

    fun respond(prefix: String): String =
        "Answers an event as the calendar's owner: 'response' accepted, declined or tentative. For a repeating " +
            "event 'scope' is required: this (the occurrence 'occurrence_id', from " +
            "${prefix}${CalendarToolNames.SEARCH}) or all. Returns event_id (the event whose answer changed) and " +
            "response. $CONTACT_CLEAR_TEXT_SENTENCE $CONTACT_KEY_SENTENCE"
}
