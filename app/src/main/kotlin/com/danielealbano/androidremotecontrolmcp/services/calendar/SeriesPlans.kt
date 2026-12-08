package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events

private const val CANNOT_SPLIT = "this series cannot be split, change this or all occurrences"
private const val NEEDS_OCCURRENCE = "required with scope all to change the time or to stop repeating"

/**
 * Where a series goes after `set_time` from the occurrence at [referenceMs] (R9, R10): the wall-clock [shift] in the
 * `EVENT_TIMEZONE` read before the change, and the new zone, all-day flag and length. Without `set_time` nothing moves.
 */
private class Moved(
    state: EventState,
    referenceMs: Long,
    newTime: StoredTime?,
) {
    val shift: (Long) -> Long =
        newTime?.let { wallClockShift(referenceMs, zoneOf(state.zoneId), it.startMs, zoneOf(it.zoneId)) } ?: { it }
    val zoneId: String = newTime?.zoneId ?: state.zoneId
    val allDay: Boolean = newTime?.allDay ?: state.allDay
    val durationMs: Long = newTime?.durationMs ?: state.durationMs

    fun timeFrom(startMs: Long): StoredTime = StoredTime(startMs, startMs + durationMs, zoneId, allDay)
}

/**
 * R10 for a series with `this_and_following` and `all`: the cut of a split and its new series, the update of the whole
 * series, stopping it from repeating, and the exceptions a split or a change of time or rule leaves behind.
 *
 * Only a LOCAL calendar's exceptions and `EXDATE` are handled here. On a synced calendar the account's sync adapter
 * decides about the exceptions, as with the AOSP Calendar app, and `EXDATE` is written back as read: an `EXDATE`
 * written by the app can make the Google sync drop the series' rule.
 */
internal class SeriesPlans(
    private val reader: EventReader,
) {
    /**
     * `this_and_following` from [fromMs]: the series cut, its exceptions from there deleted (LOCAL calendars), a new
     * series inserted.
     */
    suspend fun following(
        state: EventState,
        fromMs: Long,
        changes: EventChanges,
        related: RelatedRows,
        plan: WritePlan,
    ): Pair<EventRef, AddedRows> {
        val exceptions = cut(state, fromMs, plan)
        val moved = Moved(state, fromMs, changes.time?.value?.let(::storedTimeOf))
        val time = moved.timeFrom(moved.shift(fromMs))
        val timeValues =
            if (stopsRepeating(changes)) {
                singleTimeValues(time)
            } else {
                val base =
                    state.rrule?.let { continuedRule(storedRuleOf(it), lastStartOf(state), moved.shift, moved.allDay) }
                val rule = ruleFor(changes, base, time, moved)
                val cancelled = exceptions.filter { it.cancelled }.map { RecurrenceDate(it.originalInstanceMs) }
                val exdates =
                    if (state.calendar.local) {
                        recurrenceDatesOf(state.exdate).filter { it.ms >= fromMs } + cancelled
                    } else {
                        emptyList()
                    }
                val rdates = recurrenceDatesOf(state.rdate).filter { it.ms >= fromMs }
                seriesTimeValues(
                    time,
                    rule?.toString(),
                    shiftedText(rdates, moved),
                    state.exrule,
                    shiftedText(exdates, moved),
                )
            }
        val index = plan.add(eventInsert(copyValuesOf(state, changes) + timeValues))
        val event = EventRef.Inserted(index)
        return event to related.copy(event, plan)
    }

    /**
     * A delete with `this_and_following` from [fromMs]: the series cut and, on a LOCAL calendar, its exceptions from
     * there deleted (none are read on a synced calendar).
     */
    suspend fun followingDelete(
        state: EventState,
        fromMs: Long,
        plan: WritePlan,
    ) {
        cut(state, fromMs, plan)
    }

    /**
     * `all`: the series row updated in place, or, to stop repeating, replaced by a single event. `set_time` and
     * stopping to repeat need [referenceMs], the occurrence they refer to.
     */
    suspend fun all(
        state: EventState,
        referenceMs: Long?,
        changes: EventChanges,
        related: RelatedRows,
        plan: WritePlan,
    ): Pair<EventRef, AddedRows> {
        val reference = referenceOf(state, referenceMs, changes)
        if (stopsRepeating(changes)) return replaceBySingle(state, reference, changes, related, plan)
        val newTime = changes.time?.value?.let(::storedTimeOf)
        val moved = Moved(state, reference, newTime)
        val time = moved.timeFrom(moved.shift(state.startMs))
        val stored = state.rrule?.let(::storedRuleOf)
        val base = if (newTime != null) stored?.let { shiftedRule(it, moved.shift, moved.allDay) } else stored
        val rule = ruleFor(changes, base, time, moved)
        val moves = newTime != null || changes.recurrence != null
        val local = state.calendar.local
        val leftBehind = if (moves && local) reader.exceptionsOf(state.id) else emptyList()
        val cancelled = leftBehind.filter { it.cancelled }.map { RecurrenceDate(it.originalInstanceMs) }
        val rdate = if (newTime != null) shiftedText(recurrenceDatesOf(state.rdate), moved) else state.rdate
        val exdate =
            if (local && (newTime != null || cancelled.isNotEmpty())) {
                shiftedText(recurrenceDatesOf(state.exdate) + cancelled, moved)
            } else {
                state.exdate
            }
        val values = seriesTimeValues(time, rule?.toString(), rdate, state.exrule, exdate)
        plan.add(seriesAssert(state))
        plan.add(eventUpdate(state.id, changes.scalarValues + attendeeFlag(changes) + values))
        leftBehind.forEach { plan.add(eventDelete(it.id)) }
        return EventRef.Existing(state.id) to related.inPlace(state.id, plan)
    }

    /**
     * R10: stop repeating, like the AOSP Calendar app: the series deleted, a single event inserted in its place, on the
     * occurrence at [referenceMs], or where `set_time` moves it.
     */
    private fun replaceBySingle(
        state: EventState,
        referenceMs: Long,
        changes: EventChanges,
        related: RelatedRows,
        plan: WritePlan,
    ): Pair<EventRef, AddedRows> {
        val moved = Moved(state, referenceMs, changes.time?.value?.let(::storedTimeOf))
        val time = moved.timeFrom(moved.shift(referenceMs))
        plan.add(seriesAssert(state))
        plan.add(eventDelete(state.id))
        val index = plan.add(eventInsert(copyValuesOf(state, changes) + singleTimeValues(time)))
        val event = EventRef.Inserted(index)
        return event to related.copy(event, plan)
    }

    /**
     * R10: the series cut before [fromMs] (deleted when nothing of it stays before) and, on a LOCAL calendar, its
     * exceptions from there deleted, which it returns (none on a synced calendar).
     */
    private suspend fun cut(
        state: EventState,
        fromMs: Long,
        plan: WritePlan,
    ): List<ExceptionRow> {
        requireSplittable(state, fromMs)
        val rule = state.rrule?.let { cutRule(storedRuleOf(it), fromMs, state.allDay).toString() }
        val rdate = recurrenceDatesText(recurrenceDatesOf(state.rdate).filter { it.ms < fromMs }, state.allDay)
        val local = state.calendar.local
        val exdate =
            if (local) {
                recurrenceDatesText(recurrenceDatesOf(state.exdate).filter { it.ms < fromMs }, state.allDay)
            } else {
                state.exdate
            }
        val exceptions =
            if (local) reader.exceptionsOf(state.id).filter { it.originalInstanceMs >= fromMs } else emptyList()
        plan.add(seriesAssert(state))
        if (rule == null && rdate == null) {
            // Without an RRULE the start is no occurrence: none stays before the split, so the row goes, after its
            // exceptions (deleting an unsynced row deletes them, and their own deletes would then fail)
            exceptions.forEach { plan.add(eventDelete(it.id)) }
            plan.add(eventDelete(state.id))
        } else {
            plan.add(eventUpdate(state.id, seriesTimeValues(state.seriesTime, rule, rdate, state.exrule, exdate)))
            exceptions.forEach { plan.add(eventDelete(it.id)) }
        }
        return exceptions
    }

    /**
     * The rule a series written takes: the agent's `set_recurrence` (R9 grammar, `UNTIL` form, start day), else [base];
     * a `set_time` under an unchanged rule still has its start day checked.
     */
    private fun ruleFor(
        changes: EventChanges,
        base: RecurrenceRule?,
        time: StoredTime,
        moved: Moved,
    ): RecurrenceRule? {
        val zone = zoneOf(moved.zoneId)
        val recurrence = changes.recurrence
        if (recurrence != null) {
            val path = "${operationPath(recurrence.index)}.recurrence"
            val rule = RecurrenceRule.parse(recurrence.value.rule.orEmpty(), path)
            requireUntilForm(rule, moved.allDay, path)
            requireStartDay(rule, time.startMs, zone, path)
            return rule
        }
        changes.time?.let { set -> base?.let { requireStartDay(it, time.startMs, zone, operationPath(set.index)) } }
        return base
    }

    private fun stopsRepeating(changes: EventChanges) = changes.recurrence?.let { it.value.rule == null } == true

    /**
     * The occurrence an `all` change refers to: `occurrence_id`, required with `set_time` or to stop repeating.
     * Otherwise nothing moves, and the series start serves.
     */
    private fun referenceOf(
        state: EventState,
        referenceMs: Long?,
        changes: EventChanges,
    ): Long {
        if (referenceMs == null && (changes.time != null || stopsRepeating(changes))) {
            calendarInvalid("occurrence_id", NEEDS_OCCURRENCE)
        }
        return referenceMs ?: state.startMs
    }

    private fun shiftedText(
        dates: List<RecurrenceDate>,
        moved: Moved,
    ): String? = recurrenceDatesText(dates.map { RecurrenceDate(moved.shift(it.ms)) }, moved.allDay)

    private fun attendeeFlag(changes: EventChanges): Map<String, Any?> =
        if (changes.addedAttendees.isEmpty()) emptyMap() else mapOf(Events.HAS_ATTENDEE_DATA to 1)
}

/** The start of a counted series' last occurrence: `LAST_DATE` − its length (R10). */
private fun lastStartOf(state: EventState): Long? = state.lastDateMs?.let { it - state.durationMs }

/**
 * R10: a series with several RRULE lines, a `COUNT` rule with `RDATE` values or a null `LAST_DATE`, or a split at one
 * of the `RDATE` values of a series with an RRULE, cannot be split.
 */
internal fun requireSplittable(
    state: EventState,
    fromMs: Long,
) {
    val rule = state.rrule
    val counted = rule != null && storedRuleOf(rule).counted()
    val rdates = recurrenceDatesOf(state.rdate).map { it.ms }
    val unsplittable =
        (rule != null && '\n' in rule) ||
            (counted && (rdates.isNotEmpty() || state.lastDateMs == null)) ||
            (rule != null && fromMs in rdates)
    if (unsplittable) calendarInvalid("scope", CANNOT_SPLIT)
}
