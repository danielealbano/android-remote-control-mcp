package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.RespondedEvent

private const val RSVP_SCOPES = "this or all"

/**
 * `respond_to_calendar_event` (plan 73 R12): the calendar owner's attendee row gets the response through
 * `attendees/<id>` (the provider mirrors it into `SELF_ATTENDEE_STATUS`, which is never written); for one occurrence of
 * a series, the occurrence is copied as for R10 `this` with only that status changed.
 */
internal class EventResponses(
    private val platform: CalendarPlatform,
    private val reader: EventReader,
    private val scopes: EventScopes,
) {
    suspend fun respond(
        target: EventTarget,
        response: Int,
        markStarted: () -> Boolean,
    ): RespondedEvent {
        val state = reader.load(target.eventId)
        if (!state.calendar.canRespond) calendarFailure(CalendarError.ReadOnly(CalendarError.ReadOnlyKind.CALENDAR))
        val self = state.selfAttendee ?: calendarFailure(CalendarError.NotAttendee())
        val plan = WritePlan()
        val following = target.scope == EventScope.THIS_AND_FOLLOWING
        if (following && state.kind == EventKind.SERIES) calendarInvalid("scope", RSVP_SCOPES)
        val event =
            when (val scoped = scopes.resolve(state, target, RSVP_SCOPES)) {
                is ScopedTarget.One -> {
                    val changes = EventChanges(emptyList())
                    val related = RelatedRows(state, changes)
                    planOccurrenceCopy(state, scoped.occurrence, changes, related, plan, response).first
                }

                else -> {
                    val update =
                        CalendarWrite(
                            CalendarWrite.Kind.UPDATE,
                            CalendarQuery.Attendees(self.attendeeId),
                            mapOf(Attendees.ATTENDEE_STATUS to response),
                            expectedCount = 1,
                        )
                    plan.add(update)
                    EventRef.Existing(state.id)
                }
            }
        return platform.applyOnce(plan.writes, markStarted) { ids -> RespondedEvent(idOf(event, ids), response) }
    }
}
