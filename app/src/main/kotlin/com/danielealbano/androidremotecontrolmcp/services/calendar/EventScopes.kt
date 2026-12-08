package com.danielealbano.androidremotecontrolmcp.services.calendar

import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget

/** What a change covers (plan 73 R10). */
internal sealed interface ScopedTarget {
    val state: EventState

    /** A single event or an exception, changed through its own row. */
    data class Plain(
        override val state: EventState,
    ) : ScopedTarget

    /** A series, `this`: one occurrence. */
    data class One(
        override val state: EventState,
        val occurrence: OccurrenceSpan,
    ) : ScopedTarget

    /** A series, `this_and_following`, from [fromMs], which is not the series start. */
    data class Following(
        override val state: EventState,
        val fromMs: Long,
    ) : ScopedTarget

    /** A series, `all`; [referenceMs] is the occurrence `set_time` and stopping to repeat refer to, when given. */
    data class All(
        override val state: EventState,
        val referenceMs: Long?,
    ) : ScopedTarget
}

/**
 * R10: `scope` is required for a series and refused for a single event or an exception. `this` needs an occurrence of
 * the series in Instances; `this_and_following` (and `all`, optionally) also accept an exception's original start.
 * [allowed] names the scopes of the tool when one is missing.
 */
internal class EventScopes(
    private val reader: EventReader,
) {
    suspend fun resolve(
        state: EventState,
        target: EventTarget,
        allowed: String = "this, this_and_following or all",
    ): ScopedTarget {
        if (state.kind != EventKind.SERIES) {
            if (target.scope != null) calendarInvalid("scope", "only for repeating events")
            if (target.occurrenceId != null) calendarInvalid(OCCURRENCE_ID, "only for repeating events")
            return ScopedTarget.Plain(state)
        }
        val occurrence = target.occurrenceId
        return when (target.scope) {
            null -> {
                calendarInvalid("scope", "required for a repeating event: $allowed")
            }

            EventScope.THIS -> {
                val required = occurrence ?: calendarInvalid(OCCURRENCE_ID, "required with scope this")
                ScopedTarget.One(state, reader.occurrence(state.id, required) ?: notAnOccurrence())
            }

            EventScope.THIS_AND_FOLLOWING -> {
                val required = occurrence ?: calendarInvalid(OCCURRENCE_ID, "required with scope this_and_following")
                requireOccurrence(state, required)
                if (required == state.startMs) {
                    ScopedTarget.All(state, required)
                } else {
                    ScopedTarget.Following(state, required)
                }
            }

            EventScope.ALL -> {
                occurrence?.let { requireOccurrence(state, it) }
                ScopedTarget.All(state, occurrence)
            }
        }
    }

    /** An occurrence of the series in Instances, or the original start of one of its exceptions. */
    private suspend fun requireOccurrence(
        state: EventState,
        occurrenceMs: Long,
    ) {
        val found =
            reader.occurrence(state.id, occurrenceMs) != null ||
                reader.exceptionsOf(state.id).any { it.originalInstanceMs == occurrenceMs }
        if (!found) notAnOccurrence()
    }

    private fun notAnOccurrence(): Nothing = calendarFailure(CalendarError.NotAnOccurrence())

    private companion object {
        const val OCCURRENCE_ID = "occurrence_id"
    }
}
