package com.danielealbano.androidremotecontrolmcp.mcp.tools

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The event writes: their results are server-made ids and names (R1). */
internal fun calendarEventWriteTools(context: CalendarToolContext): List<CalendarTool> =
    listOf(createEventTool(context), updateEventTool(context), deleteEventTool(context), respondTool(context))

private fun createEventTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.CREATE,
        CalendarToolDescriptions.create(context.prefix),
        CalendarToolSchemas.create,
    ) { arguments ->
        context.keyed(CalendarToolNames.CREATE, arguments) { values, markStarted ->
            val request = CalendarEventParams.create(ContactArgumentReader(values))
            val eventId =
                context.unwrap(context.manager.createEvent(request, markStarted), CalendarToolKind.CREATE_EVENT)
            McpToolUtils.textResult(buildJsonObject { put("event_id", eventId) }.toString())
        }
    }

private fun updateEventTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.UPDATE,
        CalendarToolDescriptions.update(context.prefix),
        CalendarToolSchemas.update,
    ) { arguments ->
        context.keyed(CalendarToolNames.UPDATE, arguments) { values, markStarted ->
            val reader = ContactArgumentReader(values)
            val target = CalendarEventParams.target(values, reader)
            val operations = CalendarEventParams.operations(reader)
            val updated =
                context.unwrap(
                    context.manager.updateEvent(target, operations, markStarted),
                    CalendarToolKind.UPDATE_EVENT,
                )
            val json =
                buildJsonObject {
                    put("event_id", updated.eventId)
                    putJsonArray("added_attendee_ids") { updated.addedAttendeeIds.forEach { add(it) } }
                    putJsonArray("added_reminder_ids") { updated.addedReminderIds.forEach { add(it) } }
                }
            McpToolUtils.textResult(json.toString())
        }
    }

private fun deleteEventTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.DELETE,
        CalendarToolDescriptions.delete(context.prefix),
        CalendarToolSchemas.delete,
    ) { arguments ->
        val values = context.strict(arguments)
        val reader = ContactArgumentReader(values)
        context.requireConfirm(reader)
        val target = CalendarEventParams.target(values, reader)
        val deleted = context.unwrap(context.manager.deleteEvent(target), CalendarToolKind.DELETE_EVENT)
        val json =
            buildJsonObject {
                put("deleted_event_id", deleted.deletedEventId)
                deleted.occurrenceId?.let { put("occurrence_id", it) }
            }
        McpToolUtils.textResult(json.toString())
    }

private fun respondTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.RESPOND,
        CalendarToolDescriptions.respond(context.prefix),
        CalendarToolSchemas.respond,
    ) { arguments ->
        context.keyed(CalendarToolNames.RESPOND, arguments) { values, markStarted ->
            val reader = ContactArgumentReader(values)
            val target = CalendarEventParams.target(values, reader, CalendarToolCodes.RESPONSE_SCOPES)
            val response = CalendarEventParams.response(reader)
            val responded =
                context.unwrap(context.manager.respond(target, response, markStarted), CalendarToolKind.RESPOND)
            val json =
                buildJsonObject {
                    put("event_id", responded.eventId)
                    val name = CalendarToolCodes.nameOf(responded.response, CalendarToolCodes.STATUS_NAMES, "status")
                    put("response", name)
                }
            McpToolUtils.textResult(json.toString())
        }
    }
