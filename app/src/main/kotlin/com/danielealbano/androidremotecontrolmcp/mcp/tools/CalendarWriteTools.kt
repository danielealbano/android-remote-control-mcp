package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarUpdate
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId

private val COLOR = Regex("#[0-9A-Fa-f]{6}")
private const val HEX = 16
private const val OPAQUE = 0xFF000000

/** `create_calendar`, `update_calendar` and `delete_calendar`: their results are server-made ids (R1). */
internal fun calendarWriteTools(context: CalendarToolContext): List<CalendarTool> =
    listOf(createCalendarTool(context), updateCalendarTool(context), deleteCalendarTool(context))

/** A calendar name: not blank. */
private fun ContactArgumentReader.displayName(): String? =
    optionalString("display_name")?.also {
        if (it.isBlank()) ContactArgumentReader.invalid("display_name", "must not be blank")
    }

/** A color `#RRGGBB`, as an opaque ARGB value. */
private fun ContactArgumentReader.color(): Int? =
    optionalString("color")?.let { text ->
        if (!COLOR.matches(text)) ContactArgumentReader.invalid("color", "expected #RRGGBB")
        (OPAQUE or text.drop(1).toLong(HEX)).toInt()
    }

private fun createCalendarTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.CREATE_CALENDAR,
        CalendarToolDescriptions.createCalendar(),
        CalendarToolSchemas.createCalendar,
    ) { arguments ->
        context.keyed(CalendarToolNames.CREATE_CALENDAR, arguments) { values, markStarted ->
            val reader = ContactArgumentReader(values)
            val name = reader.displayName() ?: ContactArgumentReader.invalid("display_name", "required")
            val color = reader.color()
            val zoneId = ZoneId.systemDefault().id
            val calendarId =
                context.unwrap(
                    context.manager.createCalendar(name, color, zoneId, markStarted),
                    CalendarToolKind.CREATE_CALENDAR,
                )
            McpToolUtils.textResult(buildJsonObject { put("calendar_id", calendarId) }.toString())
        }
    }

private fun updateCalendarTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.UPDATE_CALENDAR,
        CalendarToolDescriptions.updateCalendar(),
        CalendarToolSchemas.updateCalendar,
    ) { arguments ->
        val reader = ContactArgumentReader(context.strict(arguments))
        val calendarId = reader.requireId("calendar_id")
        val update = CalendarUpdate(reader.displayName(), reader.color(), reader.optionalBoolean("visible"))
        if (update == CalendarUpdate()) ContactArgumentReader.invalid("display_name, color or visible", "required")
        context.unwrap(context.manager.updateCalendar(calendarId, update), CalendarToolKind.CHANGE_CALENDAR)
        McpToolUtils.textResult(buildJsonObject { put("calendar_id", calendarId) }.toString())
    }

private fun deleteCalendarTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.DELETE_CALENDAR,
        CalendarToolDescriptions.deleteCalendar(),
        CalendarToolSchemas.deleteCalendar,
    ) { arguments ->
        val reader = ContactArgumentReader(context.strict(arguments))
        context.requireConfirm(reader)
        val calendarId = reader.requireId("calendar_id")
        context.unwrap(context.manager.deleteCalendar(calendarId), CalendarToolKind.CHANGE_CALENDAR)
        McpToolUtils.textResult(buildJsonObject { put("deleted_calendar_id", calendarId) }.toString())
    }
