package com.danielealbano.androidremotecontrolmcp.services.contacts

/**
 * Why a [ContactsManager] call failed. The caught exception is kept as [cause] for the app only: the tools build their
 * errors from the kind alone and never show the cause, whose message can hold contact data.
 */
sealed class ContactsError(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** The contacts permission is missing. */
    class PermissionDenied(
        cause: Throwable?,
    ) : ContactsError("permission denied", cause)

    /** The change needs 500 or more provider operations, or Android refused it as too large. */
    class TooLarge(
        cause: Throwable?,
    ) : ContactsError("too large", cause)

    /** The provider failed: see [reason]. */
    class Failed(
        val reason: Reason,
        cause: Throwable?,
    ) : ContactsError("failed: $reason", cause) {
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
    ) : ContactsError("not found: $kind")

    /** The change would touch something read-only ([kind]). */
    class ReadOnly(
        val kind: ReadOnlyKind,
    ) : ContactsError("read-only: $kind")

    /** The group is in a Google account and Google's sync adapter has not uploaded it yet (no `SOURCE_ID`). */
    class GroupNotSynced : ContactsError("group not synced")

    /** The argument at [path] breaks [rule]. */
    class Invalid(
        val path: String,
        val rule: String,
    ) : ContactsError("invalid: $path")

    /** The kinds of ids a [NotFound] names, by their argument name. */
    enum class IdKind(
        val argument: String,
    ) {
        CONTACT("contact_id"),
        RAW_CONTACT("raw_contact_id"),
        ENTRY("entry_id"),
        GROUP("group_id"),
        ACCOUNT("account_id"),
    }

    /** What a [ReadOnly] would have touched. */
    enum class ReadOnlyKind {
        ACCOUNT,
        ENTRY,
        NAME,
        NOTE,
        SYSTEM_GROUP,
        MEMBERSHIP,
    }
}

/** Fails the current contacts call with [error]: every validation of the contacts logic goes through here. */
internal fun contactsFailure(error: ContactsError): Nothing = throw error
