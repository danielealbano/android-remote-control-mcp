package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.telephony.TelephonyManager
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import com.danielealbano.androidremotecontrolmcp.data.model.CallsChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEventFactory
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsPlatform
import com.danielealbano.androidremotecontrolmcp.services.calls.falseOnFailure
import com.danielealbano.androidremotecontrolmcp.services.channel.EventDispatcher
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "MCP:CallEventListener"
private const val BASELINE_TIMEOUT_MS = 1_000L
private const val ROW_READS = 5
private const val ROW_READ_INTERVAL_MS = 200L
private const val IDLE = TelephonyManager.CALL_STATE_IDLE
private const val RINGING = TelephonyManager.CALL_STATE_RINGING
private const val OFFHOOK = TelephonyManager.CALL_STATE_OFFHOOK
private const val INCOMING = "incoming"
private const val OUTGOING = "outgoing"
private const val CALL_RINGING = "ringing"
private const val CALL_STARTED = "started"

/** Whether the Calls event source runs: switched on, with the Calls permission, on a device that can make calls. */
fun shouldRunCallEvents(
    config: CallsChannelConfig,
    permitted: Boolean,
    callingSupported: Boolean,
): Boolean = config.enabled && permitted && callingSupported

/**
 * Pushes call events ([ChannelEventFactory.call]) from one legacy call state listener. Telecom reports one state for
 * all calls, so the listener follows the first call only: a waiting call sends only `ringing`.
 *
 * Constructed manually by EventChannelService because it requires the service's CoroutineScope (only available at
 * runtime, not at Hilt injection time).
 */
class CallEventListener(
    private val eventDispatcher: EventDispatcher,
    private val scope: CoroutineScope,
    private val callsPlatform: CallsPlatform,
    private val callsManager: CallsManager,
    private val partyResolver: CallPartyResolver,
) {
    @Volatile
    private var currentConfig: CallsChannelConfig = CallsChannelConfig()

    @Volatile
    private var registration: AutoCloseable? = null

    @Volatile
    private var stopped = false

    private var job: Job? = null

    fun start(config: CallsChannelConfig) {
        currentConfig = config
        val signals = Channel<CallSignal>(Channel.UNLIMITED)
        val machine = CallStateMachine(eventDispatcher, callsPlatform, callsManager, partyResolver) { currentConfig }
        job =
            scope.launch {
                if (register(signals)) {
                    // Android sends no registration callback while the default SIM is inactive
                    launch {
                        delay(BASELINE_TIMEOUT_MS)
                        signals.send(CallSignal.BaselineTimeout)
                    }
                    for (signal in signals) machine.on(signal)
                }
            }
    }

    fun stop() {
        stopped = true
        job?.cancel()
        job = null
        closeRegistration()
    }

    fun updateConfig(config: CallsChannelConfig) {
        currentConfig = config
    }

    // Registers on the launched coroutine's thread, never inside withContext, so a cancellation cannot lose the handle;
    // a registration returning after stop() is closed at once. False when Android refused it or the listener stopped.
    private fun register(signals: SendChannel<CallSignal>): Boolean {
        val handle =
            try {
                callsPlatform.registerCallStateListener { state, number ->
                    signals.trySend(CallSignal.State(state, number))
                }
            } catch (e: SecurityException) {
                refused(e)
            } catch (e: IllegalArgumentException) {
                refused(e)
            } catch (e: IllegalStateException) {
                refused(e)
            } catch (e: UnsupportedOperationException) {
                refused(e)
            }
        registration = handle
        if (stopped) closeRegistration()
        return handle != null && !stopped
    }

    private fun refused(e: RuntimeException): AutoCloseable? {
        Logger.w(TAG, "Call events not started: ${e.javaClass.simpleName}")
        return null
    }

    private fun closeRegistration() {
        registration?.let {
            registration = null
            it.close()
        }
    }
}

/** What the listener's queue carries, in arrival order. */
private sealed interface CallSignal {
    data class State(
        val state: Int,
        val number: String?,
    ) : CallSignal

    /** The 1 s baseline timer fired: a first callback after it is a transition from IDLE. */
    data object BaselineTimeout : CallSignal
}

/** The followed call, as recorded when the listener started following it. */
private data class FollowedCall(
    val direction: String?,
    val number: String?,
    val account: SimAccount?,
    val reachedOffhook: Boolean,
    val afterId: Long?,
    val callWaiting: Boolean = false,
)

/** The call events' state machine, fed one signal at a time in transition order. */
private class CallStateMachine(
    private val eventDispatcher: EventDispatcher,
    private val callsPlatform: CallsPlatform,
    private val callsManager: CallsManager,
    private val partyResolver: CallPartyResolver,
    private val config: () -> CallsChannelConfig,
) {
    // Null until the baseline
    private var state: Int? = null
    private var followed: FollowedCall? = null

    suspend fun on(signal: CallSignal) {
        when (signal) {
            CallSignal.BaselineTimeout -> if (state == null) state = IDLE
            is CallSignal.State -> onState(signal.state, signal.number?.takeIf { it.isNotEmpty() })
        }
    }

    private suspend fun onState(
        newState: Int,
        number: String?,
    ) {
        val from = state
        state = newState
        if (from != newState) Logger.d(TAG, "Call state $from → $newState")
        when {
            from == newState -> Unit
            from == null -> if (newState != IDLE) follow(if (newState == RINGING) INCOMING else null, number, newState)
            from == IDLE -> startFollowing(newState, number)
            newState == IDLE -> end()
            newState == RINGING -> waiting(number)
            else -> answered()
        }
    }

    private suspend fun startFollowing(
        newState: Int,
        number: String?,
    ) {
        val incoming = newState == RINGING
        val call = follow(if (incoming) INCOMING else OUTGOING, number, newState)
        emit(if (incoming) CALL_RINGING else CALL_STARTED, call.direction, call.number, call.account, null)
    }

    // The SIM and the log id are read first, before the party lookup and the event's dispatch
    private suspend fun follow(
        direction: String?,
        number: String?,
        callState: Int,
    ): FollowedCall {
        val account = accountIn(callState)
        val afterId = callsManager.latestCallLogId().getOrNull()
        return FollowedCall(direction, number, account, callState == OFFHOOK, afterId).also { followed = it }
    }

    // RINGING -> OFFHOOK: the followed call was answered, unless it is the waiting call's outcome (nothing)
    private suspend fun answered() {
        val call = followed?.takeUnless { it.reachedOffhook } ?: return
        followed = call.copy(reachedOffhook = true)
        emit(CALL_STARTED, INCOMING, call.number, call.account, null)
    }

    // OFFHOOK -> RINGING: the waiting call only rings; the followed call does not change
    private suspend fun waiting(number: String?) {
        followed = followed?.copy(callWaiting = true)
        emit(CALL_RINGING, INCOMING, number, accountIn(RINGING), null)
    }

    private suspend fun end() {
        val call = followed ?: return
        followed = null
        val row = logRow(call)
        val missed = !call.reachedOffhook && (row == null || row.type == CallType.MISSED)
        emit(
            if (missed) ChannelEventFactory.CALL_MISSED else ChannelEventFactory.CALL_ENDED,
            call.direction,
            call.number ?: row?.number,
            row?.account ?: call.account,
            row,
        )
    }

    // The last row created after the call started, matched on its number when known; after call waiting, a call with
    // no number cannot be told from the waiting one, so it reads none
    private suspend fun logRow(call: FollowedCall): CallLogEntry? {
        val afterId = call.afterId?.takeUnless { call.callWaiting && call.number == null } ?: return null
        var row: CallLogEntry? = null
        var reads = 0
        while (row == null && reads < ROW_READS) {
            if (reads > 0) delay(ROW_READ_INTERVAL_MS)
            row = callsManager.callLogRowFor(call.number, afterId).getOrNull()
            reads++
        }
        return row
    }

    // The first account, in slot order, in that state; a failed lookup is no SIM
    private suspend fun accountIn(callState: Int): SimAccount? =
        callsManager.listAccounts().getOrNull()?.firstOrNull { account ->
            falseOnFailure { callsPlatform.callState(account.accountId) == callState }
        }

    private suspend fun emit(
        eventType: String,
        direction: String?,
        number: String?,
        account: SimAccount?,
        row: CallLogEntry?,
    ) {
        if (!enabled(eventType)) return
        val party = partyResolver.resolve(listOf(number), omitModelNames = true).single()
        val result = eventDispatcher.dispatch(ChannelEventFactory.call(eventType, direction, party, account, row))
        Logger.d(TAG, "Dispatched $eventType: ${result.isSuccess}")
    }

    private fun enabled(eventType: String): Boolean {
        val current = config()
        return when (eventType) {
            CALL_RINGING -> current.notifyOnRinging
            CALL_STARTED -> current.notifyOnStarted
            ChannelEventFactory.CALL_ENDED -> current.notifyOnEnded
            else -> current.notifyOnMissed
        }
    }
}
