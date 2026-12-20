package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchFilter
import com.danielealbano.androidremotecontrolmcp.services.calendar.searchWindowOf
import java.time.ZoneId

private const val DEFAULT_LIMIT = 50
private const val MAX_LIMIT = 200

/** `list_calendars`, `search_calendar_events` and `get_calendar_event`: their results are device content (R1). */
internal fun calendarReadTools(context: CalendarToolContext): List<CalendarTool> =
    listOf(listCalendarsTool(context), searchTool(context), getTool(context))

private fun listCalendarsTool(context: CalendarToolContext) =
    CalendarTool(
        CalendarToolNames.LIST_CALENDARS,
        CalendarToolDescriptions.listCalendars(),
        CalendarToolSchemas.listCalendars,
    ) { arguments ->
        val reader = ContactArgumentReader(context.strict(arguments))
        val includeHidden = reader.optionalBoolean("include_hidden") ?: false
        val calendars = context.unwrap(context.manager.listCalendars(includeHidden), CalendarToolKind.READ_CALENDARS)
        val json = CalendarToolJson.calendars(calendars, context.privacy.privacyToolGate, context.privacyEnabled())
        McpToolUtils.untrustedTextResult(json.toString())
    }

private fun searchTool(context: CalendarToolContext) =
    CalendarTool(CalendarToolNames.SEARCH, CalendarToolDescriptions.search(), CalendarToolSchemas.search) { arguments ->
        val reader = ContactArgumentReader(context.strict(arguments))
        val filter = filterOf(reader)
        val limit = reader.optionalInt("limit", DEFAULT_LIMIT)
        if (limit !in 1..MAX_LIMIT) ContactArgumentReader.invalid("limit", "must be 1 to $MAX_LIMIT")
        val offset = reader.optionalInt("offset", 0)
        if (offset < 0) ContactArgumentReader.invalid("offset", "must be 0 or more")
        val page = context.unwrap(context.manager.search(filter, limit, offset), CalendarToolKind.READ_EVENTS)
        val zone = ZoneId.of(filter.zoneId)
        val json = CalendarToolJson.searchPage(page, zone, context.privacy.privacyToolGate, context.privacyEnabled())
        McpToolUtils.untrustedTextResult(json.toString())
    }

/** R13: the window (default from now, 7 days, at most 366), the trimmed query and the calendars. */
private fun filterOf(reader: ContactArgumentReader): CalendarSearchFilter {
    val from = reader.optionalString("from")?.let { CalendarTimeParams.millisOf(it, "from") }
    val to = reader.optionalString("to")?.let { CalendarTimeParams.millisOf(it, "to") }
    val (fromMs, toMs) = calendarParams { searchWindowOf(from, to, System.currentTimeMillis()) }
    val query = reader.optionalString("query")?.trim()?.takeIf { it.isNotEmpty() }
    if (query != null && query.none { it.isLetterOrDigit() }) {
        ContactArgumentReader.invalid("query", "must contain a letter or a digit")
    }
    return CalendarSearchFilter(
        fromMs = fromMs,
        toMs = toMs,
        query = query,
        calendarIds = reader.optionalIds("calendar_ids"),
        includeHidden = reader.optionalBoolean("include_hidden_calendars") ?: false,
        zoneId = ZoneId.systemDefault().id,
    )
}

private fun getTool(context: CalendarToolContext) =
    CalendarTool(CalendarToolNames.GET, CalendarToolDescriptions.get(), CalendarToolSchemas.get) { arguments ->
        val reader = ContactArgumentReader(context.strict(arguments))
        val eventId = reader.requireId("event_id")
        val detail = context.unwrap(context.manager.getEvent(eventId), CalendarToolKind.READ_EVENTS)
        val zone = ZoneId.systemDefault()
        val json = CalendarToolJson.event(detail, zone, context.privacy.privacyToolGate, context.privacyEnabled())
        McpToolUtils.untrustedTextResult(json.toString())
    }
