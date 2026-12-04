package com.danielealbano.androidremotecontrolmcp.services.calls

import com.danielealbano.androidremotecontrolmcp.data.model.CallActionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogPage
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateKind
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateSnapshot
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.data.model.SimNumber
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CallsManager] over the calls logic classes. Every action checks the call state first and refuses what Android would
 * do wrong. `place_call` reports `requested` at once when a call was already in progress; otherwise `place_call` and
 * `answer_call` wait up to 3 s for the call to start and report `requested` when it did not, never an error, also when
 * the wait itself fails.
 */
@Singleton
class CallsManagerImpl
    @Inject
    constructor(
        private val platform: CallsPlatform,
        callLog: CallLogPlatform,
    ) : CallsManager {
        private val accounts = SimAccounts(platform)
        private val states = CallStates(platform)
        private val search = CallLogSearch(callLog, platform, accounts)

        override suspend fun listAccounts(): Result<List<SimAccount>> = callsRead { accounts.list() }

        override suspend fun simNumbers(): Result<List<SimNumber>> =
            callsRead {
                accounts.list().map {
                    SimNumber(it.accountId, it.simSlot, platform.phoneNumber(it.accountId).ifEmpty { null })
                }
            }

        override suspend fun callState(): Result<CallStateSnapshot> =
            callsRead {
                val snapshot = states.snapshot(accounts.list())
                val kind = states.kindOf(snapshot)
                val account = states.accountIn(snapshot, kind)
                CallStateSnapshot(kind, account, account?.let { platform.currentCallNumber(it.accountId) })
            }

        override suspend fun placeCall(
            number: String,
            accountId: Long?,
            speaker: Boolean,
            markStarted: () -> Boolean,
        ): Result<CallActionStatus> =
            callsAction {
                val list = accounts.list()
                val account = accountId?.let { accounts.find(list, it) }
                val busy = states.kind(list) != CallStateKind.IDLE
                if (!markStarted()) throw CancellationException("The call was cancelled before it was placed")
                platform.placeCall(number, account?.handleId, account?.handleComponent, speaker)
                when {
                    busy -> CallActionStatus.REQUESTED_BUSY
                    falseOnFailure { states.waitFor(list, CallStateKind.IN_CALL) } -> CallActionStatus.DIALING
                    else -> CallActionStatus.REQUESTED_NO_START
                }
            }

        override suspend fun answer(): Result<CallActionStatus> =
            callsAction {
                val list = accounts.list()
                if (states.kind(list) != CallStateKind.RINGING) callsFailure(CallsError.NoRingingCall())
                platform.acceptRingingCall()
                val answered = falseOnFailure { states.waitFor(list, CallStateKind.IN_CALL) }
                if (answered) CallActionStatus.ANSWERED else CallActionStatus.REQUESTED_NOT_ACTIVE
            }

        override suspend fun reject(): Result<CallActionStatus> =
            callsAction {
                if (states.kind(accounts.list()) != CallStateKind.RINGING) callsFailure(CallsError.NoRingingCall())
                if (platform.inCallAudio()) callsFailure(CallsError.AnotherCallInProgress())
                if (!platform.endCall()) callsFailure(CallsError.NotEnded(rejecting = true))
                CallActionStatus.REJECTED
            }

        override suspend fun end(): Result<CallActionStatus> =
            callsAction {
                when (states.kind(accounts.list())) {
                    CallStateKind.RINGING -> callsFailure(CallsError.CallRinging())
                    CallStateKind.IDLE -> callsFailure(CallsError.NoCall())
                    CallStateKind.IN_CALL -> Unit
                }
                if (!platform.endCall()) callsFailure(CallsError.NotEnded(rejecting = false))
                CallActionStatus.ENDED
            }

        override suspend fun searchCallLog(
            filter: CallLogFilter,
            limit: Int,
            offset: Int,
        ): Result<CallLogPage> = callLogRead { search.search(filter, limit, offset) }

        override suspend fun latestCallLogId(): Result<Long> = callLogRead { search.latestId() }

        override suspend fun callLogRowFor(
            number: String?,
            afterId: Long,
        ): Result<CallLogEntry?> = callLogRead { search.rowFor(number, afterId) }
    }
