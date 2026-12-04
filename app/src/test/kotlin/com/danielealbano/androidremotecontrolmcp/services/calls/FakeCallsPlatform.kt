package com.danielealbano.androidremotecontrolmcp.services.calls

import android.telephony.TelephonyManager

internal const val HANDLE_COMPONENT = "com.android.phone/com.android.services.telephony.TelephonyConnectionService"

/** One call Android was asked to place. */
internal data class PlacedCall(
    val number: String,
    val handleId: String?,
    val handleComponent: String?,
    val speaker: Boolean,
)

/** SIM data with one call-capable handle per subscription id in [withHandles] (handle id = the subscription id). */
internal fun simData(
    subscriptions: List<SubscriptionData>,
    withHandles: List<Int> = subscriptions.map { it.subscriptionId },
    defaultVoice: Int = -1,
): SimData =
    SimData(
        subscriptions,
        withHandles.map { HandleData(it.toString(), HANDLE_COMPONENT, it) },
        defaultVoice,
    )

/** A scripted [CallsPlatform]: per-subscription states and numbers, recorded actions and the captured listener. */
internal class FakeCallsPlatform : CallsPlatform {
    var calling = true
    var sims = SimData(emptyList(), emptyList(), -1)
    val states = HashMap<Int, Int>()
    val ownNumbers = HashMap<Int, String>()
    val currentNumbers = HashMap<Int, String?>()
    var inCall = false
    var endResult = true
    var failure: Throwable? = null
    var stateFailure: Throwable? = null
    var afterPlace: () -> Unit = {}
    var afterAccept: () -> Unit = {}
    val placed = mutableListOf<PlacedCall>()
    var accepted = 0
    var ended = 0
    var listener: ((Int, String?) -> Unit)? = null
    var duringRegister: () -> Unit = {}
    var closed = 0

    private fun check() = failure?.let { throw it }

    override suspend fun callingSupported(): Boolean = calling

    override suspend fun simData(): SimData = sims.also { check() }

    override suspend fun phoneNumber(subscriptionId: Int): String = ownNumbers[subscriptionId].orEmpty()

    override suspend fun callState(subscriptionId: Int): Int {
        stateFailure?.let { throw it }
        return states[subscriptionId] ?: TelephonyManager.CALL_STATE_IDLE
    }

    override suspend fun currentCallNumber(subscriptionId: Int): String? = currentNumbers[subscriptionId]

    override suspend fun inCallAudio(): Boolean = inCall

    override suspend fun placeCall(
        number: String,
        handleId: String?,
        handleComponent: String?,
        speaker: Boolean,
    ) {
        check()
        placed += PlacedCall(number, handleId, handleComponent, speaker)
        afterPlace()
    }

    override suspend fun acceptRingingCall() {
        check()
        accepted++
        afterAccept()
    }

    override suspend fun endCall(): Boolean {
        check()
        ended++
        return endResult
    }

    override fun registerCallStateListener(callback: (state: Int, number: String?) -> Unit): AutoCloseable {
        check()
        listener = callback
        duringRegister()
        return AutoCloseable { closed++ }
    }
}
