package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedEvent

/**
 * `update_calendar_event` (plan 73 R10, R11): the event read and checked, its scope resolved, and ONE batch written:
 * a single event or exception in place; a series' occurrence, split, whole series or replacement per R10.
 */
internal class EventUpdatePlanner(
    private val platform: CalendarPlatform,
    private val reader: EventReader,
    private val scopes: EventScopes,
    private val series: SeriesPlans,
) {
    suspend fun update(
        target: EventTarget,
        operations: List<EventOperation>,
        markStarted: () -> Boolean,
    ): UpdatedEvent {
        val state = reader.load(target.eventId)
        if (!state.calendar.writable) calendarFailure(CalendarError.ReadOnly(CalendarError.ReadOnlyKind.CALENDAR))
        val changes = EventChanges(operations)
        val scoped = scopes.resolve(state, target)
        refuseSingleRecurrence(scoped, changes)
        val related = RelatedRows(state, changes)
        val plan = WritePlan()
        val (event, added) =
            when (scoped) {
                is ScopedTarget.Plain -> inPlace(state, changes, related, plan)
                is ScopedTarget.One -> planOccurrenceCopy(state, scoped.occurrence, changes, related, plan)
                is ScopedTarget.Following -> series.following(state, scoped.fromMs, changes, related, plan)
                is ScopedTarget.All -> series.all(state, scoped.referenceMs, changes, related, plan)
            }
        return platform.applyOnce(plan.writes, markStarted) { ids ->
            UpdatedEvent(
                eventId = idOf(event, ids),
                addedAttendeeIds = added.attendeeIndexes.mapNotNull { ids.getOrNull(it) },
                addedReminderIds = added.reminderIndexes.mapNotNull { ids.getOrNull(it) },
            )
        }
    }

    /** `set_recurrence` with `this`, or on an exception, would make one occurrence repeat. */
    private fun refuseSingleRecurrence(
        scoped: ScopedTarget,
        changes: EventChanges,
    ) {
        val recurrence = changes.recurrence ?: return
        val single = scoped is ScopedTarget.One || scoped.state.kind == EventKind.EXCEPTION
        if (single) {
            calendarInvalid("${operationPath(recurrence.index)}.recurrence", "a single occurrence cannot repeat")
        }
    }

    /** A single event or exception: its row updated; `set_recurrence` makes a single event a series. */
    private fun inPlace(
        state: EventState,
        changes: EventChanges,
        related: RelatedRows,
        plan: WritePlan,
    ): Pair<EventRef, AddedRows> {
        val time = changes.time?.value?.let(::storedTimeOf) ?: state.ownTime
        val recurrence = changes.recurrence
        val rule = recurrence?.value?.rule?.let { checkedRule(it, recurrence.index, time) }
        val timeValues =
            when {
                rule != null -> seriesTimeValues(time, rule.toString(), null, null, null)
                changes.time != null -> singleTimeValues(time)
                else -> emptyMap()
            }
        val flag = if (changes.addedAttendees.isEmpty()) emptyMap() else mapOf(Events.HAS_ATTENDEE_DATA to 1)
        val values = changes.scalarValues + flag + timeValues
        if (values.isNotEmpty()) plan.add(eventUpdate(state.id, values))
        return EventRef.Existing(state.id) to related.inPlace(state.id, plan)
    }

    private fun checkedRule(
        text: String,
        index: Int,
        time: StoredTime,
    ): RecurrenceRule {
        val path = "${operationPath(index)}.recurrence"
        val rule = RecurrenceRule.parse(text, path)
        requireUntilForm(rule, time.allDay, path)
        requireStartDay(rule, time.startMs, zoneOf(time.zoneId), path)
        return rule
    }
}

/** The id of the written row: an existing event, or the id of the insert at its index. */
internal fun idOf(
    event: EventRef,
    ids: List<Long?>,
): Long =
    when (event) {
        is EventRef.Existing -> event.eventId
        is EventRef.Inserted -> ids.getOrNull(event.index) ?: 0L
    }
