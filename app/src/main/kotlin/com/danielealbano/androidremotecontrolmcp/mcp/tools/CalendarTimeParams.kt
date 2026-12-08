package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

private val DATE_SHAPE = Regex("\\d{4}-\\d{2}-\\d{2}")
private val TIMED_FIELDS = listOf("start", "end", "time_zone")
private val ALL_DAY_FIELDS = listOf("start_date", "end_date")

/** The IANA zone ids `time_zone` accepts; offset ids are not among them. */
private val ZONE_IDS: Set<String> by lazy { ZoneId.getAvailableZoneIds() }

/** The R8 times of `create_calendar_event` and `set_time`, and the date-times of `search_calendar_events`. */
internal object CalendarTimeParams {
    /** A timed span (`start`, `end`, `time_zone`), or with `all_day` true the dates `start_date` to `end_date`. */
    fun time(reader: ContactArgumentReader): EventTimeInput =
        if (reader.optionalBoolean("all_day") == true) allDay(reader) else timed(reader)

    /** An ISO-8601 date-time with offset as epoch milliseconds. */
    fun millisOf(
        text: String,
        path: String,
    ): Long =
        try {
            OffsetDateTime.parse(text).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            ContactArgumentReader.invalid(path, "expected an ISO-8601 date-time with offset")
        } catch (_: ArithmeticException) {
            ContactArgumentReader.invalid(path, "out of range")
        }

    private fun timed(reader: ContactArgumentReader): EventTimeInput.Timed {
        refuse(reader, ALL_DAY_FIELDS, "only with all_day")
        val start = millisOf(reader.requireString("start"), reader.pathOf("start"))
        val end = millisOf(reader.requireString("end"), reader.pathOf("end"))
        if (end <= start) ContactArgumentReader.invalid(reader.pathOf("end"), "must be after start")
        val zone = reader.optionalString("time_zone")
        if (zone != null && zone !in ZONE_IDS) {
            ContactArgumentReader.invalid(reader.pathOf("time_zone"), "unknown time zone")
        }
        return EventTimeInput.Timed(start, end, zone ?: ZoneId.systemDefault().id)
    }

    private fun allDay(reader: ContactArgumentReader): EventTimeInput.AllDay {
        refuse(reader, TIMED_FIELDS, "not with all_day")
        val start = dateOf(reader.requireString("start_date"), reader.pathOf("start_date"))
        val end = reader.optionalString("end_date")?.let { dateOf(it, reader.pathOf("end_date")) } ?: start
        if (end.isBefore(start)) {
            ContactArgumentReader.invalid(reader.pathOf("end_date"), "must not be before start_date")
        }
        return EventTimeInput.AllDay(start, end)
    }

    /** A date `YYYY-MM-DD`, four-digit years only. */
    private fun dateOf(
        text: String,
        path: String,
    ): LocalDate {
        if (!DATE_SHAPE.matches(text)) ContactArgumentReader.invalid(path, "expected YYYY-MM-DD")
        return try {
            LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            ContactArgumentReader.invalid(path, "expected YYYY-MM-DD")
        }
    }

    /** The fields of the other kind of time are refused, not ignored. */
    private fun refuse(
        reader: ContactArgumentReader,
        names: List<String>,
        rule: String,
    ) {
        names.forEach { if (reader.optionalString(it) != null) ContactArgumentReader.invalid(reader.pathOf(it), rule) }
    }
}
