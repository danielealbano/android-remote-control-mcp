package com.danielealbano.androidremotecontrolmcp.testutil

import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogIndexEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-memory [ServerLogRepository] recording every entry synchronously, in English, for assertions, with the text
 * each entry was logged with in [texts], so a test can check the string and its values too.
 */
class RecordingServerLogRepository : ServerLogRepository {
    val entries = CopyOnWriteArrayList<ServerLogEntry>()

    /** The text of each entry of [entries], at the same index. */
    val texts = CopyOnWriteArrayList<UiText?>()

    private val _revision = MutableStateFlow(0L)
    override val revision: StateFlow<Long> = _revision.asStateFlow()

    @Synchronized
    override fun log(
        type: ServerLogEntry.Type,
        message: UiText?,
        toolName: String?,
        durationMs: Long?,
    ) {
        texts.add(message)
        entries.add(
            ServerLogEntry(
                timestamp = entries.size.toLong(),
                type = type,
                message = message?.let(EnglishStrings::format).orEmpty(),
                toolName = toolName,
                durationMs = durationMs,
            ),
        )
        _revision.update { it + 1 }
    }

    override suspend fun readIndex(): List<ServerLogIndexEntry> =
        entries.mapIndexed { slot, entry ->
            ServerLogIndexEntry(
                segmentSeq = 1,
                slot = slot,
                timestamp = entry.timestamp,
                type = entry.type,
                durationMs = entry.durationMs,
                dataOffset = 0,
                toolNameLen = 0,
                messageLen = 0,
            )
        }

    override suspend fun readEntry(ref: ServerLogIndexEntry): ServerLogEntry = entries[ref.slot]

    override suspend fun recent(count: Int): List<ServerLogEntry> = entries.takeLast(count).reversed()

    override suspend fun clear() {
        synchronized(this) {
            texts.clear()
            entries.clear()
        }
        _revision.update { it + 1 }
    }

    /** The texts of the entries of one type, in emission order. */
    @Synchronized
    fun textsOfType(type: ServerLogEntry.Type): List<UiText?> {
        val indices = entries.indices.filter { entries[it].type == type }
        return indices.map { texts[it] }
    }

    /** Entries of one type, in emission order. */
    fun ofType(type: ServerLogEntry.Type): List<ServerLogEntry> = entries.filter { it.type == type }
}
