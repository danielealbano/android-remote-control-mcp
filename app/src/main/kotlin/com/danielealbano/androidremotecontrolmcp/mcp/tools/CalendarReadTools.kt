package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchFilter
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.services.calendar.searchWindowOf
import java.time.ZoneId

private const val DEFAULT_LIMIT = 50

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
        val filter =
            filterOf(
                reader,
                context.limits.limit(Limit.CALENDAR_SEARCH_WINDOW_DAYS)?.toLong(),
            )
        val limit = reader.optionalInt("limit", DEFAULT_LIMIT)
        val maxLimit = context.limits.limit(Limit.PAGE_SIZE)
        if (limit < 1 || (maxLimit != null && limit > maxLimit)) {
            ContactArgumentReader.invalid("limit", maxLimit?.let { "must be 1 to $it" } ?: "must be 1 or more")
        }
        val offset = reader.optionalInt("offset", 0)
        if (offset < 0) ContactArgumentReader.invalid("offset", "must be 0 or more")
        val page = context.unwrap(context.manager.search(filter, limit, offset), CalendarToolKind.READ_EVENTS)
        val zone = ZoneId.of(filter.zoneId)
        val json = CalendarToolJson.searchPage(page, zone, context.privacy.privacyToolGate, context.privacyEnabled())
        McpToolUtils.untrustedTextResult(json.toString())
    }

/**
 * R13: the window (default from now, 7 days, at most the calendar search window limit), the trimmed query and the
 * calendars.
 */
private fun filterOf(
    reader: ContactArgumentReader,
    maxWindowDays: Long?,
): CalendarSearchFilter {
    val from = reader.optionalString("from")?.let { CalendarTimeParams.millisOf(it, "from") }
    val to = reader.optionalString("to")?.let { CalendarTimeParams.millisOf(it, "to") }
    val (fromMs, toMs) = calendarParams { searchWindowOf(from, to, System.currentTimeMillis(), maxWindowDays) }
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
