package com.danielealbano.androidremotecontrolmcp.services.calls

/** An active subscription as Android reports it. */
data class SubscriptionData(
    val subscriptionId: Int,
    val slot: Int,
    val displayName: String?,
    val carrierName: String?,
)

/** A call-capable `PhoneAccountHandle`: [component] as `ComponentName.flattenToString()`, with its subscription id. */
data class HandleData(
    val id: String,
    val component: String,
    val subscriptionId: Int,
)

/** The raw SIM data, with no matching (see [SimAccounts]). */
data class SimData(
    val subscriptions: List<SubscriptionData>,
    val handles: List<HandleData>,
    val defaultVoiceSubscriptionId: Int,
)

/**
 * The seam over Telecom, Telephony, Subscription and the audio mode, returning plain Kotlin data so the calls logic is
 * unit-testable. Every function but [registerCallStateListener] runs on the IO dispatcher; all throw the raw
 * exceptions.
 */
interface CallsPlatform {
    /** Whether the device can place calls (`FEATURE_TELEPHONY_CALLING`). */
    suspend fun callingSupported(): Boolean

    suspend fun simData(): SimData

    /** The SIM's own number, empty when Android does not expose it. */
    suspend fun phoneNumber(subscriptionId: Int): String

    /** The SIM's `TelephonyManager.CALL_STATE_*`. */
    suspend fun callState(subscriptionId: Int): Int

    /** The SIM's current call number from a legacy listener's first callback, null when empty or not delivered. */
    suspend fun currentCallNumber(subscriptionId: Int): String?

    /** Whether the audio mode is `MODE_IN_CALL`: while a call rings, another call is in progress. */
    suspend fun inCallAudio(): Boolean

    /** Asks Android to call [number] as given, through the handle when given, on speaker when [speaker]. */
    suspend fun placeCall(
        number: String,
        handleId: String?,
        handleComponent: String?,
        speaker: Boolean,
    )

    suspend fun acceptRingingCall()

    /** Ends the foreground call or rejects the ringing one; false when Android did not. */
    suspend fun endCall(): Boolean

    /**
     * Registers a legacy call state listener on the default `TelephonyManager` (Telecom-wide state with the number),
     * on the caller's thread, so a cancellation can never lose the returned handle; closing it unregisters.
     */
    fun registerCallStateListener(callback: (state: Int, number: String?) -> Unit): AutoCloseable
}
