package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events
import com.danielealbano.androidremotecontrolmcp.data.model.DeletedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget

/**
 * `delete_calendar_event` (plan 73 R10): a single event deleted; an exception cancelled when synced, else deleted; a
 * series' occurrence cancelled or excluded; a series cut, or deleted whole. ONE batch.
 */
internal class EventDeletes(
    private val platform: CalendarPlatform,
    private val reader: EventReader,
    private val scopes: EventScopes,
    private val series: SeriesPlans,
) {
    suspend fun delete(
        target: EventTarget,
        markStarted: () -> Boolean,
    ): DeletedEvent {
        val state = reader.load(target.eventId)
        if (!state.calendar.writable) calendarFailure(CalendarError.ReadOnly(CalendarError.ReadOnlyKind.CALENDAR))
        val plan = WritePlan()
        val occurrence =
            when (val scoped = scopes.resolve(state, target)) {
                is ScopedTarget.Plain -> {
                    plan.add(plainDelete(state))
                    null
                }

                is ScopedTarget.One -> {
                    planOccurrenceDelete(state, scoped.occurrence, plan)
                    scoped.occurrence.beginMs
                }

                is ScopedTarget.Following -> {
                    series.followingDelete(state, scoped.fromMs, plan)
                    null
                }

                is ScopedTarget.All -> {
                    plan.add(eventDelete(state.id))
                    null
                }
            }
        return platform.applyOnce(plan.writes, markStarted) { DeletedEvent(state.id, occurrence) }
    }

    /** An exception that is synced is cancelled, like the AOSP Calendar app; anything else is deleted. */
    private fun plainDelete(state: EventState): CalendarWrite =
        if (state.kind == EventKind.EXCEPTION && state.originalSyncId != null) {
            eventUpdate(state.id, mapOf(Events.STATUS to Events.STATUS_CANCELED))
        } else {
            eventDelete(state.id)
        }
}
