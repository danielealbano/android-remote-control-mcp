package com.danielealbano.androidremotecontrolmcp.services.calls

import android.provider.CallLog.Calls
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogPage
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.services.contacts.inSelection
import com.danielealbano.androidremotecontrolmcp.services.contacts.long
import com.danielealbano.androidremotecontrolmcp.services.contacts.string

// The call log TYPE values by tool name
private val TYPE_CODES =
    mapOf(
        CallType.INCOMING to Calls.INCOMING_TYPE,
        CallType.OUTGOING to Calls.OUTGOING_TYPE,
        CallType.MISSED to Calls.MISSED_TYPE,
        CallType.VOICEMAIL to Calls.VOICEMAIL_TYPE,
        CallType.REJECTED to Calls.REJECTED_TYPE,
        CallType.BLOCKED to Calls.BLOCKED_TYPE,
        CallType.ANSWERED_ELSEWHERE to Calls.ANSWERED_EXTERNALLY_TYPE,
    )
private val TYPES_BY_CODE = TYPE_CODES.entries.associate { (type, code) -> code to type }

/**
 * The call log search and the rows the call events read. No `LIKE` is ever built from input: the number only reaches
 * the platform's filter URI, and the selection is made of fixed fragments with arguments.
 */
internal class CallLogSearch(
    private val callLog: CallLogPlatform,
    private val platform: CallsPlatform,
    private val accounts: SimAccounts,
) {
    /** One page, newest first; one row more than [limit] is read to tell [CallLogPage.hasMore]. */
    suspend fun search(
        filter: CallLogFilter,
        limit: Int,
        offset: Int,
    ): CallLogPage {
        val fragments = ArrayList<String>()
        val args = ArrayList<String>()
        filter.types?.let { types ->
            fragments += inSelection(Calls.TYPE, types.size)
            types.mapTo(args) { TYPE_CODES.getValue(it).toString() }
        }
        filter.fromMillis?.let {
            fragments += "${Calls.DATE} >= ?"
            args += it.toString()
        }
        filter.toMillis?.let {
            fragments += "${Calls.DATE} < ?"
            args += it.toString()
        }
        val selection = fragments.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
        val rows = callLog.rows(filter.number, selection, args, limit + 1, offset)
        val sims = simsForRows()
        return CallLogPage(rows.take(limit).map { entryOf(it, sims) }, offset, rows.size > limit)
    }

    suspend fun latestId(): Long = callLog.latestId()

    /** The last row created after [afterId], matched on [number] when known, or null. */
    suspend fun rowFor(
        number: String?,
        afterId: Long,
    ): CallLogEntry? = callLog.rowAfter(number, afterId)?.let { entryOf(it, simsForRows()) }

    // Without the calling feature nothing touches Subscription or Telecom, so no row maps to an account
    private suspend fun simsForRows(): List<SimAccount> =
        if (platform.callingSupported()) {
            accounts.list()
        } else {
            emptyList()
        }

    private fun entryOf(
        row: CallLogRow,
        sims: List<SimAccount>,
    ): CallLogEntry {
        val allowed = row.long(Calls.NUMBER_PRESENTATION) == Calls.PRESENTATION_ALLOWED.toLong()
        return CallLogEntry(
            callId = row.long(Calls._ID) ?: 0L,
            number = row.string(Calls.NUMBER)?.takeIf { allowed && it.isNotBlank() },
            type = row.long(Calls.TYPE)?.toInt()?.let(TYPES_BY_CODE::get) ?: CallType.UNKNOWN,
            dateMillis = row.long(Calls.DATE) ?: 0L,
            durationSeconds = row.long(Calls.DURATION) ?: 0L,
            account =
                accounts.forHandle(
                    sims,
                    row.string(Calls.PHONE_ACCOUNT_ID),
                    row.string(Calls.PHONE_ACCOUNT_COMPONENT_NAME),
                ),
        )
    }
}
