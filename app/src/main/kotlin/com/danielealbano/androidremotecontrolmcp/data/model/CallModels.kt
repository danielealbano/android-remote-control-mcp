package com.danielealbano.androidremotecontrolmcp.data.model

/**
 * A SIM that can place calls. [accountId] is its subscription id, the only way the tools name it; [simSlot] is the
 * slot index Android reports (0-based). [handleId] and [handleComponent] identify its call-capable `PhoneAccountHandle`
 * (the component as `ComponentName.flattenToString()`).
 */
data class SimAccount(
    val accountId: Int,
    val simSlot: Int,
    val displayName: String?,
    val carrierName: String?,
    val defaultForCalls: Boolean,
    val handleId: String,
    val handleComponent: String,
)

/** A SIM's own phone number, null when Android does not expose it. */
data class SimNumber(
    val accountId: Int,
    val simSlot: Int,
    val phoneNumber: String?,
)

/** The call state the tools report, by its JSON name. */
enum class CallStateKind(
    val key: String,
) {
    IDLE("idle"),
    RINGING("ringing"),
    IN_CALL("in_call"),
}

/**
 * The call state: [account] is the first account in [state] (ringing first), null when idle; [number] is that account's
 * current call number, null when Android does not report it.
 */
data class CallStateSnapshot(
    val state: CallStateKind,
    val account: SimAccount?,
    val number: String?,
)

/** The call log types by their JSON names; [UNKNOWN] stands for any type outside the seven. */
enum class CallType(
    val key: String,
) {
    INCOMING("incoming"),
    OUTGOING("outgoing"),
    MISSED("missed"),
    VOICEMAIL("voicemail"),
    REJECTED("rejected"),
    BLOCKED("blocked"),
    ANSWERED_ELSEWHERE("answered_elsewhere"),
    UNKNOWN("unknown"),
}

/** A call log search: each field null when not filtered on. [fromMillis] is inclusive, [toMillis] exclusive. */
data class CallLogFilter(
    val number: String?,
    val types: Set<CallType>?,
    val fromMillis: Long?,
    val toMillis: Long?,
)

/** One call log row: [number] is null unless its presentation is allowed; [account] null when it maps to no SIM. */
data class CallLogEntry(
    val callId: Long,
    val number: String?,
    val type: CallType,
    val dateMillis: Long,
    val durationSeconds: Long,
    val account: SimAccount?,
)

/** One page of a call log search, newest first. */
data class CallLogPage(
    val calls: List<CallLogEntry>,
    val offset: Int,
    val hasMore: Boolean,
)

/**
 * What a call action did, by its JSON `status`. The three `requested` variants map to the tools' three hints: a call
 * already in progress, no call started, the answered call not active yet.
 */
enum class CallActionStatus(
    val key: String,
) {
    DIALING("dialing"),
    ANSWERED("answered"),
    REQUESTED_BUSY("requested"),
    REQUESTED_NO_START("requested"),
    REQUESTED_NOT_ACTIVE("requested"),
    REJECTED("rejected"),
    ENDED("ended"),
}

/** The contact matched to a call's number; [displayName] is null when left out under Privacy Mode. */
data class CallContact(
    val contactId: Long,
    val displayName: String?,
)

/** A call's number and its contact, as returned after Privacy Mode. */
data class CallParty(
    val number: String?,
    val contact: CallContact?,
)
