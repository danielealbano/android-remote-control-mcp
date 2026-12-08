package com.danielealbano.androidremotecontrolmcp.mcp.tools

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope

/** The names the calendar tools take and return for the provider's codes (plan 73 R10, R11, R12). */
internal object CalendarToolCodes {
    val ATTENDEE_TYPES: Map<String, Int> =
        mapOf(
            "required" to Attendees.TYPE_REQUIRED,
            "optional" to Attendees.TYPE_OPTIONAL,
            "resource" to Attendees.TYPE_RESOURCE,
        )

    val REMINDER_METHODS: Map<String, Int> =
        mapOf(
            "alert" to Reminders.METHOD_ALERT,
            "email" to Reminders.METHOD_EMAIL,
            "sms" to Reminders.METHOD_SMS,
            "alarm" to Reminders.METHOD_ALARM,
        )

    val AVAILABILITIES: Map<String, Int> =
        mapOf(
            "busy" to Events.AVAILABILITY_BUSY,
            "free" to Events.AVAILABILITY_FREE,
            "tentative" to Events.AVAILABILITY_TENTATIVE,
        )

    val ACCESS_LEVELS: Map<String, Int> =
        mapOf(
            "default" to Events.ACCESS_DEFAULT,
            "confidential" to Events.ACCESS_CONFIDENTIAL,
            "private" to Events.ACCESS_PRIVATE,
            "public" to Events.ACCESS_PUBLIC,
        )

    /** R12: the answers `respond_to_calendar_event` takes. */
    val RESPONSES: Map<String, Int> =
        mapOf(
            "accepted" to Attendees.ATTENDEE_STATUS_ACCEPTED,
            "declined" to Attendees.ATTENDEE_STATUS_DECLINED,
            "tentative" to Attendees.ATTENDEE_STATUS_TENTATIVE,
        )

    val SCOPES: Map<String, EventScope> =
        mapOf(
            "this" to EventScope.THIS,
            "this_and_following" to EventScope.THIS_AND_FOLLOWING,
            "all" to EventScope.ALL,
        )

    /** R12: the scopes `respond_to_calendar_event` takes. */
    val RESPONSE_SCOPES: Map<String, EventScope> = SCOPES.filterValues { it != EventScope.THIS_AND_FOLLOWING }

    val TYPE_NAMES: Map<Int, String> = names(ATTENDEE_TYPES) + (Attendees.TYPE_NONE to "none")

    val METHOD_NAMES: Map<Int, String> = names(REMINDER_METHODS) + (Reminders.METHOD_DEFAULT to "default")

    val AVAILABILITY_NAMES: Map<Int, String> = names(AVAILABILITIES)

    val ACCESS_NAMES: Map<Int, String> = names(ACCESS_LEVELS)

    val RELATIONSHIP_NAMES: Map<Int, String> =
        mapOf(
            Attendees.RELATIONSHIP_NONE to "none",
            Attendees.RELATIONSHIP_ATTENDEE to "attendee",
            Attendees.RELATIONSHIP_ORGANIZER to "organizer",
            Attendees.RELATIONSHIP_PERFORMER to "performer",
            Attendees.RELATIONSHIP_SPEAKER to "speaker",
        )

    val STATUS_NAMES: Map<Int, String> =
        names(RESPONSES) + (Attendees.ATTENDEE_STATUS_NONE to "none") + (Attendees.ATTENDEE_STATUS_INVITED to "invited")

    val EVENT_STATUS_NAMES: Map<Int, String> =
        mapOf(
            Events.STATUS_TENTATIVE to "tentative",
            Events.STATUS_CONFIRMED to "confirmed",
            Events.STATUS_CANCELED to "canceled",
        )

    /** R11: the name of [code] in [names], `<kind>_<code>` when unknown, null for no code. */
    fun nameOf(
        code: Int?,
        names: Map<Int, String>,
        kind: String,
    ): String? = code?.let { names[it] ?: "${kind}_$it" }

    private fun names(codes: Map<String, Int>) = codes.entries.associate { (name, code) -> code to name }
}
