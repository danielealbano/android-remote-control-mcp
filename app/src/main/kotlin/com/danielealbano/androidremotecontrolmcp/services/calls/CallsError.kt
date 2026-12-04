package com.danielealbano.androidremotecontrolmcp.services.calls

/**
 * Why a [CallsManager] call failed. The caught exception is kept as [cause] for the app only: the tools build their
 * errors from the kind alone and never show the cause, whose message can hold a number.
 */
sealed class CallsError(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** A calls permission is missing. */
    class PermissionDenied(
        cause: Throwable?,
    ) : CallsError("permission denied", cause)

    /** No SIM account has that `account_id`. */
    class AccountNotFound : CallsError("account not found")

    /** `answer_call` or `reject_call` with nothing ringing. */
    class NoRingingCall : CallsError("no ringing call")

    /** `reject_call` while another call is in progress: Android would end that call, not the ringing one. */
    class AnotherCallInProgress : CallsError("another call in progress")

    /** `end_call` while a call rings. */
    class CallRinging : CallsError("call ringing")

    /** `end_call` with no call in progress. */
    class NoCall : CallsError("no call")

    /** `endCall()` returned false: [rejecting] tells a rejection from an end. */
    class NotEnded(
        val rejecting: Boolean,
    ) : CallsError("not ended")

    /** Android refused the call action, or the phone state could not be read when [read]. */
    class Refused(
        val read: Boolean,
        cause: Throwable?,
    ) : CallsError("refused", cause)

    /** The call log could not be read. */
    class CallLogUnreadable(
        cause: Throwable?,
    ) : CallsError("call log unreadable", cause)
}

/** Fails the current calls call with [error]: every check of the calls logic goes through here. */
internal fun callsFailure(error: CallsError): Nothing = throw error
