package com.danielealbano.androidremotecontrolmcp.mcp.tools

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.EventCreateRequest
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput
import com.danielealbano.androidremotecontrolmcp.services.calendar.RecurrenceRule
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val OPERATIONS = "operations"
private const val RECURRENCE = "recurrence"
private const val OCCURRENCE_ID = "occurrence_id"

/** The code of the name [name] holds, among [names]; null when absent. */
private fun ContactArgumentReader.code(
    name: String,
    names: Map<String, Int>,
): Int? =
    optionalString(name)?.let { value ->
        names[value] ?: ContactArgumentReader.invalid(pathOf(name), "expected one of ${names.keys.joinToString("|")}")
    }

private fun ContactArgumentReader.requireCode(
    name: String,
    names: Map<String, Int>,
): Int = code(name, names) ?: ContactArgumentReader.invalid(pathOf(name), "required")

private fun ContactArgumentReader.nonBlank(name: String): String =
    requireString(name).also { if (it.isBlank()) ContactArgumentReader.invalid(pathOf(name), "must not be blank") }

/** R9: the grammar of the RRULE [text]; the calendar logic checks it against the event it goes to. */
private fun recurrenceOf(
    text: String,
    path: String,
): String = text.also { calendarParams { RecurrenceRule.parse(it, path) } }

/** R10: `occurrence_id`, an original start in epoch milliseconds: any JSON integer (before 1970 it is negative). */
private fun occurrenceIdOf(values: JsonObject): Long? {
    val value = values[OCCURRENCE_ID] ?: return null
    if (value is JsonNull) ContactArgumentReader.invalid(OCCURRENCE_ID, "must not be null")
    return (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toLongOrNull()
        ?: ContactArgumentReader.invalid(OCCURRENCE_ID, "expected an integer")
}

/** `set_recurrence`'s `recurrence`: an RRULE, or JSON null to stop repeating, read before the reader refuses nulls. */
private fun recurrenceArgument(
    values: JsonObject,
    reader: ContactArgumentReader,
): String? =
    when (values[RECURRENCE]) {
        null -> ContactArgumentReader.invalid(reader.pathOf(RECURRENCE), "required")
        JsonNull -> null
        else -> recurrenceOf(reader.requireString(RECURRENCE), reader.pathOf(RECURRENCE))
    }

/** The `update_calendar_event` operations by their `op`, each reading its fields from the operation object. */
internal val CALENDAR_OPERATION_PARSERS: Map<String, (JsonObject, ContactArgumentReader) -> EventOperation> =
    mapOf(
        "set_title" to { _, reader -> EventOperation.SetTitle(reader.nonBlank("title")) },
        "set_description" to { _, reader -> EventOperation.SetDescription(reader.requireString("text")) },
        "set_location" to { _, reader -> EventOperation.SetLocation(reader.requireString("text")) },
        "set_time" to { _, reader -> EventOperation.SetTime(CalendarTimeParams.time(reader)) },
        "set_recurrence" to { values, reader -> EventOperation.SetRecurrence(recurrenceArgument(values, reader)) },
        "set_availability" to { _, reader ->
            EventOperation.SetAvailability(reader.requireCode("availability", CalendarToolCodes.AVAILABILITIES))
        },
        "set_access" to { _, reader ->
            EventOperation.SetAccess(reader.requireCode("access", CalendarToolCodes.ACCESS_LEVELS))
        },
        "add_attendee" to { _, reader -> EventOperation.AddAttendee(CalendarEventParams.attendee(reader)) },
        "remove_attendee" to { _, reader -> EventOperation.RemoveAttendee(reader.requireId("attendee_id")) },
        "add_reminder" to { values, reader ->
            EventOperation.AddReminder(CalendarEventParams.reminder(values, reader))
        },
        "remove_reminder" to { _, reader -> EventOperation.RemoveReminder(reader.requireId("reminder_id")) },
    )

/**
 * Parses the event tools' arguments (plan 73 R8, R9, R10, R11, R12): every error is InvalidParams `<path>: <rule>`,
 * never with a value. The checks that need the event or its calendar are the calendar logic's.
 */
internal object CalendarEventParams {
    fun create(reader: ContactArgumentReader): EventCreateRequest =
        EventCreateRequest(
            calendarId = reader.requireId("calendar_id"),
            title = reader.nonBlank("title"),
            time = CalendarTimeParams.time(reader),
            description = reader.optionalString("description")?.ifEmpty { null },
            location = reader.optionalString("location")?.ifEmpty { null },
            recurrence = reader.optionalString(RECURRENCE)?.let { recurrenceOf(it, RECURRENCE) },
            availability = reader.code("availability", CalendarToolCodes.AVAILABILITIES),
            access = reader.code("access", CalendarToolCodes.ACCESS_LEVELS),
            attendees = objectsOf(reader, "attendees").map { (_, item) -> attendee(item) },
            reminders = objectsOf(reader, "reminders").map { (values, item) -> reminder(values, item) },
        )

    /** `update_calendar_event`'s `operations`: at least one, each with a known `op` and its fields beside it. */
    fun operations(reader: ContactArgumentReader): List<EventOperation> {
        val operations = objectsOf(reader, OPERATIONS)
        if (operations.isEmpty()) ContactArgumentReader.invalid(OPERATIONS, "at least one operation is required")
        return operations.map { (values, operation) ->
            val parser =
                CALENDAR_OPERATION_PARSERS[operation.requireString("op")]
                    ?: ContactArgumentReader.invalid(operation.pathOf("op"), "unknown operation")
            parser(values, operation)
        }
    }

    /** R10: `event_id` with the optional `scope` (one of [scopes]) and `occurrence_id`. */
    fun target(
        values: JsonObject,
        reader: ContactArgumentReader,
        scopes: Map<String, EventScope> = CalendarToolCodes.SCOPES,
    ): EventTarget =
        EventTarget(
            eventId = reader.requireId("event_id"),
            scope =
                reader.optionalString("scope")?.let {
                    scopes[it]
                        ?: ContactArgumentReader.invalid("scope", "expected one of ${scopes.keys.joinToString("|")}")
                },
            occurrenceId = occurrenceIdOf(values),
        )

    /** R12: the answer's status code. */
    fun response(reader: ContactArgumentReader): Int = reader.requireCode("response", CalendarToolCodes.RESPONSES)

    /** R11: an attendee: `email` (not blank), `name`, `type` (required by default). */
    fun attendee(reader: ContactArgumentReader): AttendeeInput =
        AttendeeInput(
            email = reader.nonBlank("email"),
            name = reader.optionalString("name")?.takeIf { it.isNotBlank() },
            type = reader.code("type", CalendarToolCodes.ATTENDEE_TYPES) ?: Attendees.TYPE_REQUIRED,
        )

    /** R11: a reminder: `minutes` (0 or more, required), `method` (alert by default). */
    fun reminder(
        values: JsonObject,
        reader: ContactArgumentReader,
    ): ReminderInput {
        if ("minutes" !in values) ContactArgumentReader.invalid(reader.pathOf("minutes"), "required")
        val minutes = reader.optionalInt("minutes", 0)
        if (minutes < 0) ContactArgumentReader.invalid(reader.pathOf("minutes"), "must be 0 or more")
        val method = reader.code("method", CalendarToolCodes.REMINDER_METHODS) ?: Reminders.METHOD_ALERT
        return ReminderInput(minutes, method)
    }

    /** The objects of the array [name], each as it was given and as a reader with its path. */
    private fun objectsOf(
        reader: ContactArgumentReader,
        name: String,
    ): List<Pair<JsonObject, ContactArgumentReader>> =
        reader.optionalArray(name).mapIndexed { index, value ->
            val path = "${reader.pathOf(name)}[$index]"
            val values = value as? JsonObject ?: ContactArgumentReader.invalid(path, "expected an object")
            values to ContactArgumentReader(values, path)
        }
}
