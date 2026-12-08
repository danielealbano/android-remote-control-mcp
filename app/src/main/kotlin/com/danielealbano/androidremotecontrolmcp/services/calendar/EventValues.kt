package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events

/** The writes of one batch, built in order; [add] returns the index an insert's back-references use. */
internal class WritePlan {
    val writes = mutableListOf<CalendarWrite>()

    fun add(write: CalendarWrite): Int {
        writes += write
        return writes.lastIndex
    }
}

/** R8: a single event's or an exception's time columns: `DTEND`, with `DURATION` null. */
internal fun singleTimeValues(time: StoredTime): Map<String, Any?> =
    mapOf(
        Events.DTSTART to time.startMs,
        Events.DTEND to time.endMs,
        Events.DURATION to null,
        Events.EVENT_TIMEZONE to time.zoneId,
        Events.ALL_DAY to if (time.allDay) 1 else 0,
    )

/** R8: a series' full time set, unchanged values included, so the provider refreshes its occurrences. */
internal fun seriesTimeValues(
    time: StoredTime,
    rrule: String?,
    rdate: String?,
    exrule: String?,
    exdate: String?,
): Map<String, Any?> =
    mapOf(
        Events.DTSTART to time.startMs,
        Events.DTEND to null,
        Events.DURATION to durationTextOf(time.durationMs, time.allDay),
        Events.EVENT_TIMEZONE to time.zoneId,
        Events.ALL_DAY to if (time.allDay) 1 else 0,
        Events.RRULE to rrule,
        Events.RDATE to rdate,
        Events.EXRULE to exrule,
        Events.EXDATE to exdate,
    )

/** R10 `this`: the series' columns a copy takes, non-null values only. */
internal fun copiedValues(row: CalendarRow): Map<String, Any?> =
    COPIED_EVENT_COLUMNS.mapNotNull { column -> row[column]?.let { column to it } }.toMap()

/** R4: the assert that the series row still holds the time set read. */
internal fun seriesAssert(state: EventState): CalendarWrite =
    CalendarWrite(
        CalendarWrite.Kind.ASSERT,
        CalendarQuery.Events(state.id),
        ASSERTED_SERIES_COLUMNS.associateWith { state.row[it] },
        expectedCount = 1,
    )

/** R4: the assert that no exception of [seriesId] replaces [occurrenceMs] yet. */
internal fun noExceptionAssert(
    seriesId: Long,
    occurrenceMs: Long,
): CalendarWrite =
    CalendarWrite(
        CalendarWrite.Kind.ASSERT,
        CalendarQuery.Events(),
        selection =
            "${Events.ORIGINAL_ID}=$seriesId AND ${Events.ORIGINAL_INSTANCE_TIME}=$occurrenceMs AND " +
                "${Events.DELETED}=0",
        expectedCount = 0,
    )

internal fun eventInsert(values: Map<String, Any?>): CalendarWrite =
    CalendarWrite(CalendarWrite.Kind.INSERT, CalendarQuery.Events(), values)

internal fun eventUpdate(
    eventId: Long,
    values: Map<String, Any?>,
): CalendarWrite = CalendarWrite(CalendarWrite.Kind.UPDATE, CalendarQuery.Events(eventId), values, expectedCount = 1)

internal fun eventDelete(eventId: Long): CalendarWrite =
    CalendarWrite(CalendarWrite.Kind.DELETE, CalendarQuery.Events(eventId), expectedCount = 1)
