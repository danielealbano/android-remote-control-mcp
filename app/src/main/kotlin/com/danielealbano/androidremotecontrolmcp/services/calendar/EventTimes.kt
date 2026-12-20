package com.danielealbano.androidremotecontrolmcp.services.calendar

import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The zone all-day events are stored in (plan 73 R8). */
internal const val UTC_ZONE_ID = "UTC"

private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_DAY = 86_400L
private const val DAYS_PER_WEEK = 7L
private const val MS_PER_DAY = SECONDS_PER_DAY * MS_PER_SECOND
private const val DECIMAL = 10L

// Android's Duration: an optional sign, P, then digits, W, D, H, M, S and T (ignored) in any order
private val DURATION_SHAPE = Regex("[+-]?P[0-9WDHMST]*")

private val UTC_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
private val COMPACT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

/** The time columns of an event: `DTSTART`, its end (or, for a series, start + duration), zone and all-day flag. */
internal data class StoredTime(
    val startMs: Long,
    val endMs: Long,
    val zoneId: String,
    val allDay: Boolean,
) {
    val durationMs: Long get() = endMs - startMs
}

/** R8: a timed span as given; all-day dates as UTC midnights, the end exclusive, in `UTC`. */
internal fun storedTimeOf(input: EventTimeInput): StoredTime =
    when (input) {
        is EventTimeInput.Timed -> {
            StoredTime(input.startMs, input.endMs, input.zoneId, false)
        }

        is EventTimeInput.AllDay -> {
            StoredTime(utcMidnightOf(input.startDate), utcMidnightOf(input.endDate.plusDays(1)), UTC_ZONE_ID, true)
        }
    }

internal fun utcMidnightOf(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun utcDateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDate()

/** The [EventTime] of a span: all-day as its dates (the exclusive end made inclusive, at least one day). */
internal fun eventTimeOf(
    startMs: Long,
    endMs: Long,
    allDay: Boolean,
): EventTime =
    if (allDay) {
        EventTime.AllDay(utcDateOf(startMs), utcDateOf(maxOf(endMs, startMs + MS_PER_DAY) - 1))
    } else {
        EventTime.Timed(startMs, endMs)
    }

/**
 * A `DURATION` in milliseconds, parsed like Android's `Duration`: an optional sign, `P`, `T` anywhere, and numbers
 * followed by `W`, `D`, `H`, `M` (always minutes) or `S`. Null when it does not parse.
 */
internal fun durationMsOf(text: String?): Long? {
    val value = text?.trim().orEmpty()
    if (!DURATION_SHAPE.matches(value)) return null
    var seconds = 0L
    var number = 0L
    value.substringAfter('P').forEach { char ->
        val unit = unitSeconds(char)
        if (char.isDigit()) {
            number = number * DECIMAL + (char - '0')
        } else if (unit != null) {
            seconds += number * unit
            number = 0
        }
    }
    val sign = if (value.startsWith("-")) -1L else 1L
    return sign * seconds * MS_PER_SECOND
}

private fun unitSeconds(char: Char): Long? =
    when (char) {
        'W' -> DAYS_PER_WEEK * SECONDS_PER_DAY
        'D' -> SECONDS_PER_DAY
        'H' -> SECONDS_PER_HOUR
        'M' -> SECONDS_PER_MINUTE
        'S' -> 1L
        else -> null
    }

/** R8: a series' `DURATION`, `P<seconds>S`, or for all-day `P<days>D` (at least one day). */
internal fun durationTextOf(
    durationMs: Long,
    allDay: Boolean,
): String =
    if (allDay) {
        "P${maxOf(1L, (durationMs + MS_PER_DAY - 1) / MS_PER_DAY)}D"
    } else {
        "P${durationMs / MS_PER_SECOND}S"
    }

/** An instant in UTC, `yyyyMMddTHHmmssZ` (R9). */
internal fun utcDateTimeText(ms: Long): String = UTC_DATE_TIME.format(Instant.ofEpochMilli(ms))

/** A date, `yyyyMMdd` (R9). */
internal fun compactDateText(date: LocalDate): String = COMPACT_DATE.format(date)

/** Whether an all-day span's dates overlap the dates of [fromMs] to [toMs] − 1 ms in [zone] (R13). */
internal fun allDayOverlaps(
    time: EventTime.AllDay,
    fromMs: Long,
    toMs: Long,
    zone: ZoneId,
): Boolean {
    val firstDate = Instant.ofEpochMilli(fromMs).atZone(zone).toLocalDate()
    val lastDate = Instant.ofEpochMilli(toMs - 1).atZone(zone).toLocalDate()
    return !time.startDate.isAfter(lastDate) && !time.endDate.isBefore(firstDate)
}
