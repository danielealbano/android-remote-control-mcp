package com.danielealbano.androidremotecontrolmcp.mcp.tools

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private fun JsonObjectBuilder.property(
    name: String,
    type: String,
    description: String,
) {
    putJsonObject(name) {
        put("type", type)
        put("description", description)
    }
}

private fun JsonObjectBuilder.idProperty(
    name: String,
    description: String,
) {
    putJsonObject(name) {
        put("type", "integer")
        put("minimum", 1)
        put("description", description)
    }
}

private fun JsonObjectBuilder.enumProperty(
    name: String,
    values: Collection<String>,
    description: String,
) {
    putJsonObject(name) {
        put("type", "string")
        putJsonArray("enum") { values.forEach { add(it) } }
        put("description", description)
    }
}

private fun JsonObjectBuilder.keyProperty() {
    putJsonObject("idempotency_key") {
        put("type", "string")
        put("minLength", 1)
        put("maxLength", CONTACT_KEY_MAX_LENGTH)
        put("description", CONTACT_KEY_SENTENCE)
    }
}

private fun JsonObjectBuilder.confirmProperty() = property("confirm", "boolean", CONTACT_CONFIRM_SENTENCE)

/** R8: the times of an event. */
private fun JsonObjectBuilder.timeProperties() {
    property("start", "string", "Start, an ISO-8601 date-time with offset")
    property("end", "string", "End, an ISO-8601 date-time with offset, after start")
    property("time_zone", "string", "The event's IANA time zone (default the phone's)")
    property("all_day", "boolean", "An all-day event: start_date and end_date instead of start, end and time_zone")
    property("start_date", "string", "All-day: the first day, YYYY-MM-DD")
    property("end_date", "string", "All-day: the last day, YYYY-MM-DD (default start_date)")
}

/** R11: an attendee's and a reminder's fields. */
private fun JsonObjectBuilder.attendeeProperties() {
    property("email", "string", "The attendee's e-mail address")
    property("name", "string", "The attendee's name")
    enumProperty("type", CalendarToolCodes.ATTENDEE_TYPES.keys, "The attendee type (default required)")
}

private fun JsonObjectBuilder.reminderProperties() {
    putJsonObject("minutes") {
        put("type", "integer")
        put("minimum", 0)
        put("description", "Minutes before the start")
    }
    enumProperty("method", CalendarToolCodes.REMINDER_METHODS.keys, "How to remind (default alert)")
}

private fun objectArray(
    description: String,
    properties: JsonObjectBuilder.() -> Unit,
): JsonObject =
    buildJsonObject {
        put("type", "array")
        putJsonObject("items") {
            put("type", "object")
            putJsonObject("properties") { properties() }
        }
        put("description", description)
    }

/** R10: the target of an event change. */
private fun JsonObjectBuilder.targetProperties(scopes: Collection<String>) {
    idProperty("event_id", "The event")
    enumProperty("scope", scopes, "Which occurrences of a repeating event: required for one, refused otherwise")
    property("occurrence_id", "integer", "The occurrence of a repeating event: its original start, epoch ms")
}

/** The input schemas of the calendar tools (plan 73). */
internal object CalendarToolSchemas {
    val listCalendars =
        ToolSchema(
            properties = buildJsonObject { property("include_hidden", "boolean", "Also list hidden calendars") },
            required = emptyList(),
        )

    val createCalendar =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("display_name", "string", "The calendar's name")
                    property("color", "string", "The color, #RRGGBB")
                    keyProperty()
                },
            required = listOf("display_name", "idempotency_key"),
        )

    val updateCalendar =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("calendar_id", "The calendar")
                    property("display_name", "string", "The new name (local calendars only)")
                    property("color", "string", "The new color, #RRGGBB (local calendars only)")
                    property("visible", "boolean", "Show or hide the calendar")
                },
            required = listOf("calendar_id"),
        )

    val deleteCalendar =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("calendar_id", "The local calendar")
                    confirmProperty()
                },
            required = listOf("calendar_id", "confirm"),
        )

    val search =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("from", "string", "From this ISO-8601 date-time with offset (default now)")
                    property("to", "string", "To this ISO-8601 date-time with offset (default from + 7 days)")
                    property("query", "string", "Text to find; missing or blank finds every event")
                    putJsonObject("calendar_ids") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "integer") }
                        put("description", "Only these calendars")
                    }
                    property("include_hidden_calendars", "boolean", "Also search hidden calendars")
                    property("limit", "integer", "Events per page, up to the page size limit in the app (default 50)")
                    property("offset", "integer", "Events to skip, from 0 (default 0)")
                },
            required = emptyList(),
        )

    val get =
        ToolSchema(
            properties = buildJsonObject { idProperty("event_id", "The event") },
            required = listOf("event_id"),
        )

    val create =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("calendar_id", "A writable calendar")
                    keyProperty()
                    property("title", "string", "The title")
                    timeProperties()
                    property("description", "string", "The description")
                    property("location", "string", "The location")
                    property("recurrence", "string", "An RRULE, for a repeating event")
                    enumProperty("availability", CalendarToolCodes.AVAILABILITIES.keys, "Busy, free or tentative")
                    enumProperty("access", CalendarToolCodes.ACCESS_LEVELS.keys, "Who can see the event")
                    put("attendees", objectArray("The guests") { attendeeProperties() })
                    put("reminders", objectArray("The reminders") { reminderProperties() })
                },
            required = listOf("calendar_id", "idempotency_key", "title"),
        )

    val update =
        ToolSchema(
            properties =
                buildJsonObject {
                    targetProperties(CalendarToolCodes.SCOPES.keys)
                    keyProperty()
                    putJsonObject("operations") {
                        put("type", "array")
                        put("minItems", 1)
                        putJsonObject("items") {
                            put("type", "object")
                            putJsonObject("properties") { operationProperties() }
                            putJsonArray("required") { add("op") }
                        }
                    }
                },
            required = listOf("event_id", "idempotency_key", "operations"),
        )

    val delete =
        ToolSchema(
            properties =
                buildJsonObject {
                    targetProperties(CalendarToolCodes.SCOPES.keys)
                    confirmProperty()
                },
            required = listOf("event_id", "confirm"),
        )

    val respond =
        ToolSchema(
            properties =
                buildJsonObject {
                    targetProperties(CalendarToolCodes.RESPONSE_SCOPES.keys)
                    enumProperty("response", CalendarToolCodes.RESPONSES.keys, "The answer")
                    keyProperty()
                },
            required = listOf("event_id", "response", "idempotency_key"),
        )

    /** The fields of every `update_calendar_event` operation, flat beside its `op`. */
    private fun JsonObjectBuilder.operationProperties() {
        enumProperty("op", CALENDAR_OPERATION_PARSERS.keys, "The operation")
        property("title", "string", "set_title: the title")
        property("text", "string", "set_description, set_location: the text; empty removes it")
        timeProperties()
        putJsonObject("recurrence") {
            putJsonArray("type") {
                add("string")
                add("null")
            }
            put("description", "set_recurrence: an RRULE, or null to stop repeating")
        }
        enumProperty("availability", CalendarToolCodes.AVAILABILITIES.keys, "set_availability: busy, free or tentative")
        enumProperty("access", CalendarToolCodes.ACCESS_LEVELS.keys, "set_access: who can see the event")
        attendeeProperties()
        idProperty("attendee_id", "remove_attendee: the attendee")
        reminderProperties()
        idProperty("reminder_id", "remove_reminder: the reminder")
    }
}
