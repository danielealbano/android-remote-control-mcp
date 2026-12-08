package com.danielealbano.androidremotecontrolmcp.services.calendar

import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DATE_VALUE = Regex("\\d{8}")
private val LOCAL_VALUE = Regex("\\d{8}T\\d{6}")
private val UTC_VALUE = Regex("\\d{8}T\\d{6}Z")
private val COMPACT_LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private val COMPACT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

/** One `EXDATE` or `RDATE` value: its instant, as the provider's recurrence code reads it (plan 73 R9). */
internal data class RecurrenceDate(
    val ms: Long,
)

/**
 * The values of an `EXDATE` or `RDATE` column: lines joined by `\n`, each an optional `<TZID>;` then comma-separated
 * `yyyyMMdd` (midnight in that zone), `yyyyMMddTHHmmss` (in that zone, UTC without one) or `yyyyMMddTHHmmssZ` (UTC).
 * A value or zone that does not parse is skipped (the provider skips the event's expansion on it anyway).
 */
internal fun recurrenceDatesOf(text: String?): List<RecurrenceDate> =
    text
        .orEmpty()
        .split('\n')
        .filter { it.isNotBlank() }
        .flatMap { line ->
            val zone = zoneOfLine(line)
            line
                .substringAfter(';', line)
                .split(',')
                .mapNotNull { value -> zone?.let { instantOf(value.trim(), it) }?.let(::RecurrenceDate) }
        }

/** The zone of a `<TZID>;` line, UTC without one; null when the zone is unknown. */
private fun zoneOfLine(line: String): ZoneId? {
    if (';' !in line) return ZoneOffset.UTC
    return zoneOrNull(line.substringBefore(';').trim())
}

private fun instantOf(
    value: String,
    zone: ZoneId,
): Long? =
    try {
        when {
            UTC_VALUE.matches(value) -> LocalDateTime.parse(value.dropLast(1), COMPACT_LOCAL).toInstant(ZoneOffset.UTC)
            LOCAL_VALUE.matches(value) -> LocalDateTime.parse(value, COMPACT_LOCAL).atZone(zone).toInstant()
            DATE_VALUE.matches(value) -> LocalDate.parse(value, COMPACT_DATE).atStartOfDay(zone).toInstant()
            else -> null
        }?.toEpochMilli()
    } catch (_: DateTimeException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

/** [dates] as one UTC line (`yyyyMMddTHHmmssZ`, all-day `yyyyMMdd`), or null when there are none. */
internal fun recurrenceDatesText(
    dates: List<RecurrenceDate>,
    allDay: Boolean,
): String? = dates.takeIf { it.isNotEmpty() }?.joinToString(",") { untilTextOf(it.ms, allDay) }

/** [text] with [ms] added as a new UTC line (R9), so the values already there are kept as written. */
internal fun appendRecurrenceDate(
    text: String?,
    ms: Long,
    allDay: Boolean,
): String {
    val value = untilTextOf(ms, allDay)
    return if (text.isNullOrBlank()) value else "$text\n$value"
}

/**
 * The wall-clock shift from [fromMs] read in [fromZone] to [toMs] read in [toZone] (R9): a value is read in [fromZone],
 * moved by the same local date-time difference, and placed in [toZone].
 */
internal fun wallClockShift(
    fromMs: Long,
    fromZone: ZoneId,
    toMs: Long,
    toZone: ZoneId,
): (Long) -> Long {
    val shift = Duration.between(localOf(fromMs, fromZone), localOf(toMs, toZone))
    return { ms ->
        localOf(ms, fromZone)
            .plus(shift)
            .atZone(toZone)
            .toInstant()
            .toEpochMilli()
    }
}

private fun localOf(
    ms: Long,
    zone: ZoneId,
): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

/** The zone of an `EVENT_TIMEZONE` value, UTC when it is missing or unknown. */
internal fun zoneOf(id: String?): ZoneId = id?.let(::zoneOrNull) ?: ZoneOffset.UTC

private fun zoneOrNull(id: String): ZoneId? =
    try {
        ZoneId.of(id)
    } catch (_: DateTimeException) {
        null
    }
