package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders

/** The account name of the calendars `create_calendar` makes, also their owner account (plan 73 Task 1.3). */
internal const val APP_CALENDAR_ACCOUNT = "Android Remote Control MCP"

/** The color of a created calendar when none is given (`#039BE5`, opaque). */
internal const val DEFAULT_CALENDAR_COLOR = 0xFF039BE5.toInt()

internal val CALENDAR_COLUMNS =
    listOf(
        Calendars._ID,
        Calendars.CALENDAR_DISPLAY_NAME,
        Calendars.ACCOUNT_NAME,
        Calendars.ACCOUNT_TYPE,
        Calendars.CALENDAR_ACCESS_LEVEL,
        Calendars.VISIBLE,
        Calendars.IS_PRIMARY,
        Calendars.CALENDAR_COLOR,
        Calendars.OWNER_ACCOUNT,
        Calendars.ALLOWED_REMINDERS,
        Calendars.ALLOWED_AVAILABILITY,
        Calendars.ALLOWED_ATTENDEE_TYPES,
        Calendars.MAX_REMINDERS,
    )

/** R10 `this`: the series columns an exception, a standalone copy and a new series take (non-null values only). */
internal val COPIED_EVENT_COLUMNS =
    listOf(
        Events.CALENDAR_ID,
        Events.TITLE,
        Events.DESCRIPTION,
        Events.EVENT_LOCATION,
        Events.AVAILABILITY,
        Events.ACCESS_LEVEL,
        Events.EVENT_TIMEZONE,
        Events.EVENT_END_TIMEZONE,
        Events.ALL_DAY,
        Events.EVENT_COLOR,
        Events.EVENT_COLOR_KEY,
        Events.GUESTS_CAN_MODIFY,
        Events.GUESTS_CAN_INVITE_OTHERS,
        Events.GUESTS_CAN_SEE_GUESTS,
        Events.HAS_ATTENDEE_DATA,
        Events.ORGANIZER,
    )

/** R4: the series columns a series write asserts still hold the values read. */
internal val ASSERTED_SERIES_COLUMNS =
    listOf(Events.DTSTART, Events.DURATION, Events.RRULE, Events.RDATE, Events.EXDATE)

internal val EVENT_COLUMNS =
    (
        listOf(Events._ID) + COPIED_EVENT_COLUMNS +
            listOf(
                Events.DTSTART,
                Events.DTEND,
                Events.DURATION,
                Events.RRULE,
                Events.RDATE,
                Events.EXRULE,
                Events.EXDATE,
                Events.ORIGINAL_ID,
                Events.ORIGINAL_SYNC_ID,
                Events.ORIGINAL_INSTANCE_TIME,
                Events.STATUS,
                Events._SYNC_ID,
                Events.LAST_DATE,
                Events.DELETED,
            )
    ).distinct()

internal val ATTENDEE_COLUMNS =
    listOf(
        Attendees._ID,
        Attendees.EVENT_ID,
        Attendees.ATTENDEE_NAME,
        Attendees.ATTENDEE_EMAIL,
        Attendees.ATTENDEE_RELATIONSHIP,
        Attendees.ATTENDEE_TYPE,
        Attendees.ATTENDEE_STATUS,
    )

internal val REMINDER_COLUMNS = listOf(Reminders._ID, Reminders.EVENT_ID, Reminders.MINUTES, Reminders.METHOD)
