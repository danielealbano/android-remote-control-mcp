package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events

// R10, a series with `this`: one occurrence changed, answered or deleted

/** A series' row values with its full time set as read and [exdate] (R8). */
internal fun seriesValuesWith(
    state: EventState,
    exdate: String?,
): Map<String, Any?> = seriesTimeValues(state.seriesTime, state.rrule, state.rdate, state.exrule, exdate)

/**
 * The values of a row copied from [state] (R10 `this` column list and `STATUS`, never the `ORIGINAL_*` columns) with
 * [changes] applied; `HAS_ATTENDEE_DATA` becomes 1 when the call adds attendees.
 */
internal fun copyValuesOf(
    state: EventState,
    changes: EventChanges,
): Map<String, Any?> =
    copiedValues(state.row) +
        (Events.STATUS to (state.status ?: Events.STATUS_CONFIRMED)) +
        changes.scalarValues +
        (if (changes.addedAttendees.isEmpty()) emptyMap() else mapOf(Events.HAS_ATTENDEE_DATA to 1))

/** R10: a single-occurrence change on a series of a synced account needs its `_SYNC_ID`. */
private fun requireSynced(state: EventState) {
    if (state.syncId == null) calendarFailure(CalendarError.NotSynced())
}

/** The `ORIGINAL_*` columns of an exception of [state] replacing [occurrence] (R10, like the AOSP Calendar app). */
private fun exceptionColumns(
    state: EventState,
    occurrence: OccurrenceSpan,
): Map<String, Any?> =
    mapOf(
        Events.ORIGINAL_SYNC_ID to state.syncId,
        Events.ORIGINAL_INSTANCE_TIME to occurrence.beginMs,
        Events.ORIGINAL_ALL_DAY to if (state.allDay) 1 else 0,
    )

/**
 * R10 `this` for an update or a response: on a synced series an exception row replacing [occurrence]; on a LOCAL one,
 * [occurrence] added to the series `EXDATE` and a single event in its place. The copy takes the series' attendees
 * (with the self attendee's status [selfStatus] when given) and reminders, with [changes] applied.
 */
internal fun planOccurrenceCopy(
    state: EventState,
    occurrence: OccurrenceSpan,
    changes: EventChanges,
    related: RelatedRows,
    plan: WritePlan,
    selfStatus: Int? = null,
): Pair<EventRef, AddedRows> {
    val time =
        changes.time?.value?.let(::storedTimeOf)
            ?: StoredTime(occurrence.beginMs, occurrence.endMs, state.zoneId, state.allDay)
    val values = copyValuesOf(state, changes) + singleTimeValues(time)
    val index =
        if (state.calendar.local) {
            val exdate = appendRecurrenceDate(state.exdate, occurrence.beginMs, state.allDay)
            plan.add(seriesAssert(state))
            plan.add(eventUpdate(state.id, seriesValuesWith(state, exdate)))
            plan.add(eventInsert(values))
        } else {
            requireSynced(state)
            plan.add(noExceptionAssert(state.id, occurrence.beginMs))
            plan.add(eventInsert(values + exceptionColumns(state, occurrence)))
        }
    val event = EventRef.Inserted(index)
    return event to related.copy(event, plan, selfStatus)
}

/** R10 `this` for a delete: a cancelled exception on a synced series; the occurrence in `EXDATE` on a LOCAL one. */
internal fun planOccurrenceDelete(
    state: EventState,
    occurrence: OccurrenceSpan,
    plan: WritePlan,
) {
    if (state.calendar.local) {
        val exdate = appendRecurrenceDate(state.exdate, occurrence.beginMs, state.allDay)
        plan.add(seriesAssert(state))
        plan.add(eventUpdate(state.id, seriesValuesWith(state, exdate)))
    } else {
        requireSynced(state)
        plan.add(noExceptionAssert(state.id, occurrence.beginMs))
        val time = StoredTime(occurrence.beginMs, occurrence.endMs, state.zoneId, state.allDay)
        val values =
            copiedValues(state.row) + singleTimeValues(time) + exceptionColumns(state, occurrence) +
                (Events.STATUS to Events.STATUS_CANCELED)
        plan.add(eventInsert(values))
    }
}
