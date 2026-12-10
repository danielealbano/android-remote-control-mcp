package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import kotlinx.coroutines.flow.StateFlow

/**
 * Lightweight reference to one stored log entry: everything needed to render a list row except the
 * variable-length strings, plus the coordinates ([segmentSeq], [slot], [dataOffset]) to load them.
 */
data class ServerLogIndexEntry(
    val segmentSeq: Int,
    val slot: Int,
    val timestamp: Long,
    val type: ServerLogEntry.Type,
    val durationMs: Long?,
    val dataOffset: Int,
    val toolNameLen: Int,
    val messageLen: Int,
) {
    /** Stable identity for list keys and caches (segment sequences are never reused in-process). */
    val cacheKey: String get() = "$segmentSeq:$slot:$timestamp"
}

/**
 * Process-wide sink and reader for the server log shown in the in-app logs viewer.
 * Writes are non-blocking ([log] enqueues to a single writer); reads are suspend and IO-bound.
 */
interface ServerLogRepository {
    /** Bumped after every persisted write and after [clear]; collect to refresh views. */
    val revision: StateFlow<Long>

    /**
     * Enqueues an entry. Never blocks. [message] is written in the app's language of this moment (an entry keeps the
     * language it was written in), none being an empty message; message and toolName are sanitized before persisting.
     */
    fun log(
        type: ServerLogEntry.Type,
        message: UiText?,
        toolName: String? = null,
        durationMs: Long? = null,
    )

    /** Full index, oldest → newest (global order across segments). */
    suspend fun readIndex(): List<ServerLogIndexEntry>

    /** Materializes one entry (loads toolName/message bytes from disk). */
    suspend fun readEntry(ref: ServerLogIndexEntry): ServerLogEntry

    /** The [count] most recent entries, newest first, fully materialized. */
    suspend fun recent(count: Int): List<ServerLogEntry>

    /** Deletes all persisted entries. */
    suspend fun clear()
}

/** Logs a failed authentication from [clientIp], or from an unknown address when it is null. */
fun ServerLogRepository.logAuthFailure(clientIp: String?) {
    if (clientIp == null) {
        log(ServerLogEntry.Type.AUTH, R.string.log_auth_failed_unknown_address)
    } else {
        log(ServerLogEntry.Type.AUTH, R.string.log_auth_failed, clientIp)
    }
}

/** Enqueues an entry whose message is the string resource [messageRes] formatted with [args]. */
fun ServerLogRepository.log(
    type: ServerLogEntry.Type,
    @StringRes messageRes: Int,
    vararg args: Any,
) = log(type, UiText(messageRes, args.toList()))
