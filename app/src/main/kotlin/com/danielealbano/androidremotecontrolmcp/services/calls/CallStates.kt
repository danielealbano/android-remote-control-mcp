package com.danielealbano.androidremotecontrolmcp.services.calls

import android.telephony.TelephonyManager
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateKind
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import kotlinx.coroutines.delay

private const val POLL_INTERVAL_MS = 100L
private const val POLLS = 30

/**
 * The call state the calls tools use, from each SIM account's `getCallStateForSubscription()`: ringing when one rings,
 * in call when one is off hook, else idle. It covers SIM calls only, the calls the actions can act on.
 */
internal class CallStates(
    private val platform: CallsPlatform,
) {
    /** Each of [accounts] with its `CALL_STATE_*`, in order. */
    suspend fun snapshot(accounts: List<SimAccount>): List<Pair<SimAccount, Int>> =
        accounts.map { account -> account to platform.callState(account.accountId) }

    suspend fun kind(accounts: List<SimAccount>): CallStateKind = kindOf(snapshot(accounts))

    fun kindOf(states: List<Pair<SimAccount, Int>>): CallStateKind =
        when {
            states.any { it.second == TelephonyManager.CALL_STATE_RINGING } -> CallStateKind.RINGING
            states.any { it.second == TelephonyManager.CALL_STATE_OFFHOOK } -> CallStateKind.IN_CALL
            else -> CallStateKind.IDLE
        }

    /** The first account in [kind]'s state, null for idle. */
    fun accountIn(
        states: List<Pair<SimAccount, Int>>,
        kind: CallStateKind,
    ): SimAccount? {
        val code =
            when (kind) {
                CallStateKind.RINGING -> TelephonyManager.CALL_STATE_RINGING
                CallStateKind.IN_CALL -> TelephonyManager.CALL_STATE_OFFHOOK
                CallStateKind.IDLE -> null
            }
        return code?.let { wanted -> states.firstOrNull { it.second == wanted }?.first }
    }

    /** Polls every 100 ms for up to 3 s until [kind] reaches [wanted]; whether it did. */
    suspend fun waitFor(
        accounts: List<SimAccount>,
        wanted: CallStateKind,
    ): Boolean {
        var reached = false
        var polls = 0
        while (!reached && polls < POLLS) {
            delay(POLL_INTERVAL_MS)
            reached = kind(accounts) == wanted
            polls++
        }
        return reached
    }
}
