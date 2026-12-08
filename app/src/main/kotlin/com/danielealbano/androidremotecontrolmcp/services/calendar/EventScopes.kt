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

    /** A series, `this_and_following`, from [fromMs], which is not the first occurrence. */
    data class Following(
        override val state: EventState,
        val fromMs: Long,
    ) : ScopedTarget

    /** A series, `all`; [referenceMs] is the occurrence `set_time` refers to (the first by default). */
    data class All(
        override val state: EventState,
        val referenceMs: Long,
    ) : ScopedTarget
}

/**
 * R10: `scope` is required for a series and refused for a single event or an exception. `this` needs an occurrence of
 * the series in Instances; `this_and_following` (and `all`, optionally) also accept an exception's original start.
 */
internal class EventScopes(
    private val reader: EventReader,
) {
    suspend fun resolve(
        state: EventState,
        target: EventTarget,
    ): ScopedTarget {
        if (state.kind != EventKind.SERIES) {
            if (target.scope != null) calendarInvalid("scope", "only for repeating events")
            if (target.occurrenceId != null) calendarInvalid(OCCURRENCE_ID, "only with scope")
            return ScopedTarget.Plain(state)
        }
        val occurrence = target.occurrenceId
        return when (target.scope) {
            null -> {
                calendarInvalid("scope", "required for a repeating event: this, this_and_following or all")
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
                ScopedTarget.All(state, occurrence ?: state.firstOccurrenceMs)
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
