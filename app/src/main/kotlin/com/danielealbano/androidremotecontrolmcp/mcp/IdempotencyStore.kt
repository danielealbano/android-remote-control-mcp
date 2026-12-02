package com.danielealbano.androidremotecontrolmcp.mcp

import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

private const val RECORD_TTL_MS = 24L * 60 * 60 * 1000
private const val MAX_RECORDED = 4096

/** The keyed tools' argument holding the key, left out of the fingerprint. */
internal const val IDEMPOTENCY_KEY_ARGUMENT = "idempotency_key"

/** The answer to a keyed call while the server is stopping or stopped, and to the calls still waiting for a change. */
internal const val SERVER_STOPPED_MESSAGE = "The server stopped before the change was made: nothing was written"

/** The answer to a key used again with other arguments. */
internal const val KEY_REUSED_MESSAGE = "idempotency_key was already used with different arguments"

/**
 * Runs a keyed write tool call once per (tool name, `idempotency_key`), so a retry never repeats a change.
 *
 * The call's block (the whole handler) runs in the store's own scope, and every caller with the same key awaits it.
 * A block calls `markStarted` right before its provider call: from then on nothing cancels it, while an entry still
 * `PENDING` is cancelled when its last caller leaves or the server stops, and its block writes nothing. A result that
 * is not an error is recorded for 24 h (at most [MAX_RECORDED], oldest out), and so is a [RecordedFailure]; any other
 * failure removes the entry, so a retry runs again.
 */
@Singleton
class IdempotencyStore internal constructor(
    dispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
) {
    @Inject
    constructor(
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(ioDispatcher, System::currentTimeMillis)

    /** Thrown by a block to record [error] under its key, so retries get it too (a change with an unknown outcome). */
    class RecordedFailure(
        val error: McpToolException,
    ) : Exception(error.message)

    private enum class State { PENDING, STARTED, CANCELLED }

    private sealed interface Outcome {
        class Returned(
            val result: CallToolResult,
        ) : Outcome

        class Failed(
            val error: Throwable,
        ) : Outcome
    }

    private data class EntryKey(
        val toolName: String,
        val key: String,
    )

    private class Entry(
        val key: EntryKey,
        val fingerprint: String,
    ) {
        val state = AtomicReference(State.PENDING)
        val result = CompletableDeferred<Outcome>()
        var waiters = 0
        var job: Job? = null
        var outcome: Outcome? = null
        var completedAt = 0L

        fun markStarted(): Boolean = state.compareAndSet(State.PENDING, State.STARTED)
    }

    private class Joined(
        val entry: Entry,
        val recorded: Outcome?,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private val running = HashMap<EntryKey, Entry>()

    // In completion order, so the oldest is first
    private val recorded = LinkedHashMap<EntryKey, Entry>()
    private var closed = false

    /**
     * Runs [block] once for the key [key] of [toolName] and returns its result, or throws its failure. [arguments] are
     * the call's arguments as received: the same key with other arguments is refused.
     */
    suspend fun runOnce(
        toolName: String,
        key: String,
        arguments: JsonObject,
        block: suspend (markStarted: () -> Boolean) -> CallToolResult,
    ): CallToolResult {
        val joined = join(EntryKey(toolName, key), fingerprintOf(arguments), block)
        val outcome =
            joined.recorded ?: try {
                joined.entry.result.await()
            } catch (e: CancellationException) {
                leave(joined.entry)
                throw e
            }
        return when (outcome) {
            is Outcome.Returned -> outcome.result
            is Outcome.Failed -> throw outcome.error
        }
    }

    /** Refuses new keys until [onServerStart], and ends every entry not started yet: nothing is written for them. */
    fun onServerStopping() {
        val stopped =
            synchronized(lock) {
                closed = true
                val pending = running.values.filter { it.state.compareAndSet(State.PENDING, State.CANCELLED) }
                // Completed before the jobs are cancelled, so a cancelled block never answers the waiters itself
                pending.forEach { entry ->
                    running.remove(entry.key)
                    entry.result.complete(Outcome.Failed(McpToolException.ActionFailed(SERVER_STOPPED_MESSAGE)))
                }
                pending
            }
        stopped.forEach { it.job?.cancel() }
    }

    /** Accepts keyed calls again. */
    fun onServerStart() {
        synchronized(lock) { closed = false }
    }

    private fun join(
        entryKey: EntryKey,
        fingerprint: String,
        block: suspend (markStarted: () -> Boolean) -> CallToolResult,
    ): Joined =
        synchronized(lock) {
            purgeExpired()
            val existing = running[entryKey] ?: recorded[entryKey]
            if (existing != null && existing.fingerprint != fingerprint) {
                throw McpToolException.InvalidParams(KEY_REUSED_MESSAGE)
            }
            // Only a new key is refused while stopped: a retry still gets its recorded or running change
            if (existing == null && closed) throw McpToolException.ActionFailed(SERVER_STOPPED_MESSAGE)
            val entry = existing ?: start(Entry(entryKey, fingerprint), block)
            if (entry.outcome == null) entry.waiters++
            Joined(entry, entry.outcome)
        }

    private fun start(
        entry: Entry,
        block: suspend (markStarted: () -> Boolean) -> CallToolResult,
    ): Entry {
        running[entry.key] = entry
        // Like every other state change, the start happens under the lock
        val markStarted = { synchronized(lock) { entry.markStarted() } }
        entry.job = scope.launch { finish(entry, runCatching { block(markStarted) }) }
        return entry
    }

    private fun finish(
        entry: Entry,
        result: Result<CallToolResult>,
    ) {
        val error = result.exceptionOrNull()
        val outcome =
            when {
                error is RecordedFailure -> Outcome.Failed(error.error)
                error != null -> Outcome.Failed(error)
                else -> Outcome.Returned(result.getOrThrow())
            }
        val keep = error is RecordedFailure || (outcome is Outcome.Returned && outcome.result.isError != true)
        synchronized(lock) {
            // A cancelled entry was already removed, and the key may run again in another entry
            if (running[entry.key] === entry) {
                running.remove(entry.key)
                if (keep) record(entry, outcome)
            }
        }
        entry.result.complete(outcome)
    }

    private fun record(
        entry: Entry,
        outcome: Outcome,
    ) {
        entry.outcome = outcome
        entry.completedAt = clock()
        recorded[entry.key] = entry
        while (recorded.size > MAX_RECORDED) recorded.remove(recorded.keys.first())
    }

    private fun purgeExpired() {
        val now = clock()
        val entries = recorded.values.iterator()
        while (entries.hasNext() && now - entries.next().completedAt >= RECORD_TTL_MS) entries.remove()
    }

    private fun leave(entry: Entry) {
        synchronized(lock) {
            entry.waiters--
            if (entry.waiters == 0 && entry.state.compareAndSet(State.PENDING, State.CANCELLED)) {
                if (running[entry.key] === entry) running.remove(entry.key)
                entry.job?.cancel()
            }
        }
    }
}

/** The SHA-256 of [arguments] without `idempotency_key`, with the keys sorted at every level. */
internal fun fingerprintOf(arguments: JsonObject): String {
    val canonical = canonical(JsonObject(arguments - IDEMPOTENCY_KEY_ARGUMENT)).toString()
    return MessageDigest
        .getInstance("SHA-256")
        .digest(canonical.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

private fun canonical(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to canonical(it.value) })
        is JsonArray -> JsonArray(element.map(::canonical))
        else -> element
    }
