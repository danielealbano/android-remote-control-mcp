package com.danielealbano.androidremotecontrolmcp.services.calendar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val FREQ = "FREQ"
private const val UNTIL = "UNTIL"
private const val COUNT = "COUNT"
private const val INTERVAL = "INTERVAL"
private const val BYDAY = "BYDAY"
private const val BYMONTHDAY = "BYMONTHDAY"
private const val MS_PER_SECOND = 1_000L

private val RRULE_PREFIX = Regex("^RRULE:", RegexOption.IGNORE_CASE)
private val KNOWN_PARTS =
    setOf(
        FREQ,
        UNTIL,
        COUNT,
        INTERVAL,
        "BYSECOND",
        "BYMINUTE",
        "BYHOUR",
        BYDAY,
        BYMONTHDAY,
        "BYYEARDAY",
        "BYWEEKNO",
        "BYMONTH",
        "BYSETPOS",
        "WKST",
    )
private val FREQUENCIES = listOf("SECONDLY", "MINUTELY", "HOURLY", "DAILY", "WEEKLY", "MONTHLY", "YEARLY")
private val UNTIL_DATE = Regex("\\d{8}")
private val UNTIL_UTC = Regex("\\d{8}T\\d{6}Z")
private val UNTIL_ANY = Regex("\\d{8}(T\\d{6}Z?)?")
private val COMPACT_LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private val COMPACT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
private val DAY_CODES =
    mapOf(
        "MO" to DayOfWeek.MONDAY,
        "TU" to DayOfWeek.TUESDAY,
        "WE" to DayOfWeek.WEDNESDAY,
        "TH" to DayOfWeek.THURSDAY,
        "FR" to DayOfWeek.FRIDAY,
        "SA" to DayOfWeek.SATURDAY,
        "SU" to DayOfWeek.SUNDAY,
    )

/** Fails with the R9 message at [path]. */
private fun invalidRule(
    path: String,
    reason: String,
): Nothing = calendarInvalid(path, "not a valid RRULE ($reason)")

/** An RRULE as its `KEY=VALUE` parts, in order (plan 73 R9). */
internal class RecurrenceRule(
    val parts: List<Pair<String, String>>,
) {
    fun value(key: String): String? = parts.firstOrNull { it.first == key }?.second

    /** This rule without the [removed] parts and with [key] set to [value]: in place, or right after `FREQ` if new. */
    fun with(
        key: String,
        value: String,
        vararg removed: String,
    ): RecurrenceRule {
        val kept = parts.filter { it.first !in removed }
        if (kept.any { it.first == key }) {
            return RecurrenceRule(kept.map { if (it.first == key) key to value else it })
        }
        val at = kept.indexOfFirst { it.first == FREQ } + 1
        return RecurrenceRule(kept.take(at) + (key to value) + kept.drop(at))
    }

    override fun toString(): String = parts.joinToString(";") { "${it.first}=${it.second}" }

    companion object {
        /**
         * The R9 grammar check of an agent's rule: a leading `RRULE:` is removed, the rule is upper-cased, and empty
         * parts are skipped. `UNTIL`'s form against the all-day flag and the start day are checked when the event is
         * known ([requireUntilForm], [requireStartDay]).
         */
        fun parse(
            text: String,
            path: String,
        ): RecurrenceRule {
            val value = text.trim().replace(RRULE_PREFIX, "").uppercase()
            if ('\n' in value || '\r' in value) invalidRule(path, "one rule only")
            val parts = value.split(';').filter { it.isNotBlank() }.map { partOf(it, path) }
            parts.groupBy { it.first }.filter { it.value.size > 1 }.keys.firstOrNull()?.let {
                invalidRule(path, "repeated part $it")
            }
            return RecurrenceRule(parts).also { it.checkValues(path) }
        }

        private fun partOf(
            part: String,
            path: String,
        ): Pair<String, String> {
            val key = part.substringBefore('=', "").trim()
            val value = part.substringAfter('=', "").trim()
            if (key.isEmpty() || value.isEmpty()) invalidRule(path, "each part must be KEY=VALUE")
            if (key !in KNOWN_PARTS) invalidRule(path, "unknown part, the parts are ${KNOWN_PARTS.joinToString()}")
            return key to value
        }
    }

    private fun checkValues(path: String) {
        if (value(FREQ) !in FREQUENCIES) invalidRule(path, "FREQ must be one of ${FREQUENCIES.joinToString()}")
        listOf(COUNT, INTERVAL).forEach { key ->
            val number = value(key) ?: return@forEach
            if ((number.toIntOrNull() ?: 0) < 1) invalidRule(path, "$key must be an integer of 1 or more")
        }
        if (value(COUNT) != null && value(UNTIL) != null) invalidRule(path, "COUNT and UNTIL cannot both be set")
        val until = value(UNTIL)
        if (until != null && !UNTIL_ANY.matches(until)) invalidRule(path, "UNTIL must be yyyyMMddTHHmmssZ or yyyyMMdd")
    }
}

/** R9: `UNTIL` is `yyyyMMddTHHmmssZ` for a timed event and `yyyyMMdd` for an all-day one. */
internal fun requireUntilForm(
    rule: RecurrenceRule,
    allDay: Boolean,
    path: String,
) {
    val until = rule.value(UNTIL) ?: return
    when {
        allDay && !UNTIL_DATE.matches(until) -> invalidRule(path, "UNTIL must be yyyyMMdd for an all-day event")
        !allDay && !UNTIL_UTC.matches(until) -> invalidRule(path, "UNTIL must be yyyyMMddTHHmmssZ for a timed event")
    }
}

/**
 * R9: Android always counts the start as an occurrence, so a `WEEKLY` rule with `BYDAY` must include the start's
 * weekday and a `MONTHLY` rule with only positive `BYMONTHDAY` values the start's day of month, in [zone].
 */
internal fun requireStartDay(
    rule: RecurrenceRule,
    startMs: Long,
    zone: ZoneId,
    path: String,
) {
    val start = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
    val byDay = rule.value(BYDAY)
    if (rule.value(FREQ) == "WEEKLY" && byDay != null) {
        val days = byDay.split(',').mapNotNull { DAY_CODES[it.trim().takeLast(2)] }
        if (start.dayOfWeek !in days) invalidRule(path, "BYDAY must include the start day")
    }
    val monthDays = rule.value(BYMONTHDAY)?.split(',')?.map { it.trim().toIntOrNull() }
    val positive = monthDays != null && monthDays.all { it != null && it > 0 }
    if (rule.value(FREQ) == "MONTHLY" && positive && start.dayOfMonth !in monthDays.orEmpty()) {
        invalidRule(path, "BYMONTHDAY must include the start day")
    }
}

/** The instant of an `UNTIL` value: a date at UTC midnight, a date-time in UTC (with or without `Z`). */
internal fun untilMsOf(text: String): Long? =
    try {
        if (UNTIL_DATE.matches(text)) {
            utcMidnightOf(LocalDate.parse(text, COMPACT_DATE))
        } else {
            LocalDateTime.parse(text.removeSuffix("Z"), COMPACT_LOCAL).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
    } catch (_: DateTimeException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

/** An `UNTIL` value for [ms]: the date for an all-day event, else UTC `yyyyMMddTHHmmssZ`. */
internal fun untilTextOf(
    ms: Long,
    allDay: Boolean,
): String = if (allDay) compactDateText(utcDateOf(ms)) else utcDateTimeText(ms)

/**
 * R10 `this_and_following`: the rule of the series kept before [occurrenceMs], without `COUNT` and with `UNTIL` one
 * second before it (all-day: the day before).
 */
internal fun cutRule(
    rule: RecurrenceRule,
    occurrenceMs: Long,
    allDay: Boolean,
): RecurrenceRule {
    val until =
        if (allDay) {
            compactDateText(utcDateOf(occurrenceMs).minusDays(1))
        } else {
            utcDateTimeText(occurrenceMs - MS_PER_SECOND)
        }
    return rule.with(UNTIL, until, COUNT)
}

/**
 * R10 `this_and_following`: the rule of the new series, ending where the old one ended moved by [shift]. An `UNTIL`
 * moves; a `COUNT` becomes `UNTIL` = [lastStartMs] moved; no end stays no end. [allDay] is the new series' flag.
 */
internal fun continuedRule(
    rule: RecurrenceRule,
    lastStartMs: Long?,
    shift: (Long) -> Long,
    allDay: Boolean,
): RecurrenceRule {
    val oldUntil = rule.value(UNTIL)?.let(::untilMsOf)
    val end = oldUntil ?: lastStartMs.takeIf { rule.value(COUNT) != null }
    return end?.let { rule.with(UNTIL, untilTextOf(shift(it), allDay), COUNT) } ?: rule
}

/** R9: a series' rule after its start moved by [shift]: an `UNTIL` moves and takes the [allDay] form. */
internal fun shiftedRule(
    rule: RecurrenceRule,
    shift: (Long) -> Long,
    allDay: Boolean,
): RecurrenceRule {
    val until = rule.value(UNTIL)?.let(::untilMsOf) ?: return rule
    return rule.with(UNTIL, untilTextOf(shift(until), allDay))
}

/** Whether a stored rule has `COUNT`. */
internal fun RecurrenceRule.counted(): Boolean = value(COUNT) != null

/** A stored rule as [RecurrenceRule], kept as written (no check): the provider already accepted it. */
internal fun storedRuleOf(text: String): RecurrenceRule =
    RecurrenceRule(
        text
            .split(';')
            .filter { it.contains('=') }
            .map { it.substringBefore('=').uppercase() to it.substringAfter('=') },
    )
