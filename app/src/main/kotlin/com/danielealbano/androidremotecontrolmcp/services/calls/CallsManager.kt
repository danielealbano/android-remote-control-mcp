package com.danielealbano.androidremotecontrolmcp.services.calls

import com.danielealbano.androidremotecontrolmcp.data.model.CallActionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogPage
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateSnapshot
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.data.model.SimNumber

/**
 * The phone's calls as the calls tools and the call events use them. Every call returns a [Result] whose failure is a
 * [CallsError]. [placeCall] takes the keyed tool's `markStarted` (see
 * [com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore]), called right before Android is asked to call:
 * when it returns false nothing is placed.
 */
interface CallsManager {
    suspend fun listAccounts(): Result<List<SimAccount>>

    suspend fun simNumbers(): Result<List<SimNumber>>

    suspend fun callState(): Result<CallStateSnapshot>

    suspend fun placeCall(
        number: String,
        accountId: Long?,
        speaker: Boolean,
        markStarted: () -> Boolean,
    ): Result<CallActionStatus>

    suspend fun answer(): Result<CallActionStatus>

    suspend fun reject(): Result<CallActionStatus>

    suspend fun end(): Result<CallActionStatus>

    suspend fun searchCallLog(
        filter: CallLogFilter,
        limit: Int,
        offset: Int,
    ): Result<CallLogPage>

    /** The highest call log row id, so a call's own row can be told from earlier ones. */
    suspend fun latestCallLogId(): Result<Long>

    /** The last row created after [afterId], matched on [number] when known. */
    suspend fun callLogRowFor(
        number: String?,
        afterId: Long,
    ): Result<CallLogEntry?>
}
