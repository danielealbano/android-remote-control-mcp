package com.danielealbano.androidremotecontrolmcp.services.calendar

/**
 * Why a [CalendarManager] call failed (plan 73 R15). The caught exception is kept as [cause] for the app only: the
 * tools build their errors from the kind alone and never show the cause, whose message can hold calendar data.
 */
sealed class CalendarError(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** The calendar permission is missing. */
    class PermissionDenied(
        cause: Throwable?,
    ) : CalendarError("permission denied", cause)

    /** Android refused the batch as too large. */
    class TooLarge(
        cause: Throwable?,
    ) : CalendarError("too large", cause)

    /** The provider failed: see [reason]. */
    class Failed(
        val reason: Reason,
        cause: Throwable?,
    ) : CalendarError("failed: $reason", cause) {
        enum class Reason {
            /** A row the change expected was changed or removed meanwhile; nothing was written. */
            CHANGED,

            /** The provider refused the change or the read; nothing was written. */
            REFUSED,

            /** The provider call failed in a way that leaves unknown whether the change was made. */
            UNKNOWN,
        }
    }

    /** No row with that id ([kind] names the argument), or it was deleted. */
    class NotFound(
        val kind: IdKind,
    ) : CalendarError("not found: $kind")

    /** The change would touch a calendar it may not change ([kind]). */
    class ReadOnly(
        val kind: ReadOnlyKind,
    ) : CalendarError("read-only: $kind")

    /** A single-occurrence change on a series of a synced account that has no `_SYNC_ID` yet. */
    class NotSynced : CalendarError("not synced")

    /** The calendar owner is not an attendee of the event. */
    class NotAttendee : CalendarError("not an attendee")

    /** `occurrence_id` is not an occurrence of the series (the tools name the search tool in their message). */
    class NotAnOccurrence : CalendarError("not an occurrence")

    /** The argument at [path] breaks [rule]. */
    class Invalid(
        val path: String,
        val rule: String,
    ) : CalendarError("invalid: $path")

    /** The kinds of ids a [NotFound] names, by their argument name. */
    enum class IdKind(
        val argument: String,
    ) {
        CALENDAR("calendar_id"),
        EVENT("event_id"),
        ATTENDEE("attendee_id"),
        REMINDER("reminder_id"),
    }

    /** What a [ReadOnly] refused: a calendar that is not writable, or one that is not on the phone. */
    enum class ReadOnlyKind {
        CALENDAR,
        NOT_LOCAL,
    }
}

/** Fails the current calendar call with [error]: every validation of the calendar logic goes through here. */
internal fun calendarFailure(error: CalendarError): Nothing = throw error

/** Fails the current calendar call with an [CalendarError.Invalid] at [path]. */
internal fun calendarInvalid(
    path: String,
    rule: String,
): Nothing = calendarFailure(CalendarError.Invalid(path, rule))
