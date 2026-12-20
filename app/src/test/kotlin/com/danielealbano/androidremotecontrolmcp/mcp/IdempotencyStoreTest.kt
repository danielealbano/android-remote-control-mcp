package com.danielealbano.androidremotecontrolmcp.mcp

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val TOOL = "create_contact"
private const val DAY_MS = 24L * 60 * 60 * 1000
private const val RACE_ROUNDS = 200
private const val BARRIER_TIMEOUT_S = 10L

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("IdempotencyStore")
class IdempotencyStoreTest {
    private var now = 0L

    private fun TestScope.newStore() = IdempotencyStore(StandardTestDispatcher(testScheduler)) { now }

    private fun ok(text: String) = CallToolResult(content = listOf(TextContent(text = text)))

    private fun textOf(result: CallToolResult) = (result.content.single() as TextContent).text

    private val arguments =
        buildJsonObject {
            put("idempotency_key", "k")
            put("account_id", "abcd1234")
            putJsonObject("name") {
                put("given", "Ann")
                put("family", "Lee")
            }
            putJsonArray("phones") { add(buildJsonObject { put("number", "5550100") }) }
        }

    // The same arguments with the keys in another order at every level
    private val reordered =
        buildJsonObject {
            putJsonArray("phones") { add(buildJsonObject { put("number", "5550100") }) }
            putJsonObject("name") {
                put("family", "Lee")
                put("given", "Ann")
            }
            put("account_id", "abcd1234")
            put("idempotency_key", "k")
        }

    private suspend fun failureOf(block: suspend () -> Unit): Throwable? = runCatching { block() }.exceptionOrNull()

    @Test
    fun `retry returns the recorded result`() =
        runTest {
            val store = newStore()
            val runs = AtomicInteger()

            val first =
                store.runOnce(TOOL, "k", arguments) { markStarted ->
                    runs.incrementAndGet()
                    markStarted()
                    ok("done")
                }
            val retry = store.runOnce(TOOL, "k", reordered) { ok("again").also { runs.incrementAndGet() } }

            assertSame(first, retry)
            assertEquals(1, runs.get())
        }

    @Test
    fun `same key with different arguments is invalid params`() =
        runTest {
            val store = newStore()
            store.runOnce(TOOL, "k", arguments) { ok("done") }
            val runs = AtomicInteger()
            val changed = JsonObject(arguments + ("account_id" to arguments.getValue("idempotency_key")))

            val error = failureOf { store.runOnce(TOOL, "k", changed) { ok("again").also { runs.incrementAndGet() } } }

            val refused = assertInstanceOf(McpToolException.InvalidParams::class.java, error)
            assertEquals(KEY_REUSED_MESSAGE, refused.message)
            assertEquals(0, runs.get())
        }

    @Test
    fun `concurrent calls run the block once`() =
        runTest {
            val store = newStore()
            val runs = AtomicInteger()
            val gate = CompletableDeferred<Unit>()
            val block: suspend (() -> Boolean) -> CallToolResult = {
                runs.incrementAndGet()
                gate.await()
                ok("done")
            }

            val first = async { store.runOnce(TOOL, "k", arguments, block) }
            val second = async { store.runOnce(TOOL, "k", reordered, block) }
            runCurrent()
            gate.complete(Unit)

            assertSame(first.await(), second.await())
            assertEquals(1, runs.get())

            val failure = McpToolException.ActionFailed("refused")
            val failGate = CompletableDeferred<Unit>()
            val failing: suspend (() -> Boolean) -> CallToolResult = {
                failGate.await()
                throw failure
            }
            val third = async { failureOf { store.runOnce(TOOL, "f", arguments, failing) } }
            val fourth = async { failureOf { store.runOnce(TOOL, "f", arguments, failing) } }
            runCurrent()
            failGate.complete(Unit)

            assertSame(failure, third.await())
            assertSame(failure, fourth.await())
        }

    @Test
    fun `cancellation before start writes nothing and after start records`() =
        runTest {
            val store = newStore()
            val gate = CompletableDeferred<Unit>()
            var wrote = false
            val caller =
                launch {
                    store.runOnce(TOOL, "before", arguments) { markStarted ->
                        withContext(NonCancellable) { gate.await() }
                        if (markStarted()) wrote = true
                        ok("written")
                    }
                }
            runCurrent()
            caller.cancel()
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertFalse(wrote)
            assertEquals("new", textOf(store.runOnce(TOOL, "before", arguments) { ok("new") }))

            val afterGate = CompletableDeferred<Unit>()
            val runs = AtomicInteger()
            val startedCaller =
                launch {
                    store.runOnce(TOOL, "after", arguments) { markStarted ->
                        runs.incrementAndGet()
                        assertTrue(markStarted())
                        afterGate.await()
                        ok("written")
                    }
                }
            runCurrent()
            startedCaller.cancel()
            runCurrent()
            afterGate.complete(Unit)
            runCurrent()

            assertEquals("written", textOf(store.runOnce(TOOL, "after", arguments) { ok("again") }))
            assertEquals(1, runs.get())
        }

    @Test
    fun `markStarted and cancel race resolves to one state`() =
        runTest {
            val store = IdempotencyStore(Dispatchers.Default) { System.currentTimeMillis() }
            withContext(Dispatchers.Default) {
                repeat(RACE_ROUNDS) { round ->
                    val key = "race-$round"
                    val barrier = CyclicBarrier(2)
                    val writes = AtomicInteger()
                    val caller =
                        launch {
                            runCatching {
                                store.runOnce(TOOL, key, arguments) { markStarted ->
                                    barrier.await(BARRIER_TIMEOUT_S, TimeUnit.SECONDS)
                                    if (!markStarted()) throw CancellationException("not started")
                                    writes.incrementAndGet()
                                    ok("written")
                                }
                            }
                        }
                    barrier.await(BARRIER_TIMEOUT_S, TimeUnit.SECONDS)
                    caller.cancel()
                    caller.join()
                    val reruns = AtomicInteger()

                    val retry = store.runOnce(TOOL, key, arguments) { ok("again").also { reruns.incrementAndGet() } }

                    if (writes.get() == 1) {
                        assertEquals("written", textOf(retry))
                        assertEquals(0, reruns.get())
                    } else {
                        assertEquals(0, writes.get())
                        assertEquals(1, reruns.get())
                    }
                }
            }
        }

    @Test
    fun `failures are not recorded except after the provider call`() =
        runTest {
            val store = newStore()
            val runs = AtomicInteger()

            failureOf {
                store.runOnce(TOOL, "invalid", arguments) {
                    runs.incrementAndGet()
                    throw McpToolException.InvalidParams("name: required")
                }
            }
            store.runOnce(TOOL, "invalid", arguments) { ok("retried").also { runs.incrementAndGet() } }
            store.runOnce(TOOL, "error", arguments) {
                runs.incrementAndGet()
                CallToolResult(content = listOf(TextContent(text = "failed")), isError = true)
            }
            store.runOnce(TOOL, "error", arguments) { ok("retried").also { runs.incrementAndGet() } }
            assertEquals(4, runs.get())

            // The read-back failed after the change: the block answers what it knows, which is kept
            val ids =
                store.runOnce(TOOL, "readback", arguments) { markStarted ->
                    markStarted()
                    ok("""{"contact_id":null,"raw_contact_id":7}""")
                }
            assertSame(ids, store.runOnce(TOOL, "readback", arguments) { ok("again").also { runs.incrementAndGet() } })

            val unknown = McpToolException.ActionFailed("The outcome is unknown")
            val first =
                failureOf {
                    store.runOnce(TOOL, "unknown", arguments) { markStarted ->
                        markStarted()
                        throw IdempotencyStore.RecordedFailure(unknown)
                    }
                }
            val retry =
                failureOf { store.runOnce(TOOL, "unknown", arguments) { ok("again").also { runs.incrementAndGet() } } }

            assertSame(unknown, first)
            assertSame(unknown, retry)
            assertEquals(4, runs.get())
        }

    @Test
    fun `expiry and cap`() =
        runTest {
            val store = newStore()
            val runs = AtomicInteger()
            store.runOnce(TOOL, "old", arguments) { ok("first") }

            now = DAY_MS - 1
            assertEquals("first", textOf(store.runOnce(TOOL, "old", arguments) { ok("again") }))
            now = DAY_MS
            assertEquals("again", textOf(store.runOnce(TOOL, "old", arguments) { ok("again") }))

            val gate = CompletableDeferred<Unit>()
            val running =
                async {
                    store.runOnce(TOOL, "running", arguments) {
                        runs.incrementAndGet()
                        gate.await()
                        ok("running")
                    }
                }
            runCurrent()
            repeat(4097) { index -> store.runOnce(TOOL, "key-$index", arguments) { ok("value-$index") } }

            // "old" and key-0 were the oldest of 4098 recorded results
            assertEquals("value-1", textOf(store.runOnce(TOOL, "key-1", arguments) { ok("again-1") }))
            assertEquals("again-0", textOf(store.runOnce(TOOL, "key-0", arguments) { ok("again-0") }))
            val joined =
                async { store.runOnce(TOOL, "running", arguments) { ok("rerun").also { runs.incrementAndGet() } } }
            runCurrent()
            gate.complete(Unit)
            assertSame(running.await(), joined.await())
            assertEquals(1, runs.get())
        }

    @Test
    fun `server stop`() =
        runTest {
            val store = newStore()
            val pendingGate = CompletableDeferred<Unit>()
            var wrote = false
            val pending =
                async {
                    failureOf {
                        store.runOnce(TOOL, "pending", arguments) { markStarted ->
                            withContext(NonCancellable) { pendingGate.await() }
                            if (markStarted()) wrote = true
                            ok("written")
                        }
                    }
                }
            val startedGate = CompletableDeferred<Unit>()
            val started =
                async {
                    store.runOnce(TOOL, "started", arguments) { markStarted ->
                        markStarted()
                        startedGate.await()
                        ok("written")
                    }
                }
            runCurrent()

            store.onServerStopping()
            pendingGate.complete(Unit)
            startedGate.complete(Unit)
            runCurrent()

            val stopped = assertInstanceOf(McpToolException.ActionFailed::class.java, pending.await())
            assertEquals(SERVER_STOPPED_MESSAGE, stopped.message)
            assertFalse(wrote)
            assertEquals("written", textOf(started.await()))
            val closed = failureOf { store.runOnce(TOOL, "new", arguments) { ok("new") } }
            val refused = assertInstanceOf(McpToolException.ActionFailed::class.java, closed)
            assertEquals(SERVER_STOPPED_MESSAGE, refused.message)
            // Only a new key is refused: a retry of the started change still gets its result
            assertEquals("written", textOf(store.runOnce(TOOL, "started", arguments) { ok("again") }))

            store.onServerStart()

            assertEquals("written", textOf(store.runOnce(TOOL, "started", arguments) { ok("again") }))
            assertEquals("new", textOf(store.runOnce(TOOL, "new", arguments) { ok("new") }))

            // Unconfined: the stop's cancel resumes the block at once, and its waiter still gets the message
            val unconfined = IdempotencyStore(Dispatchers.Unconfined) { now }
            val resumed = async { failureOf { unconfined.runOnce(TOOL, "resumed", arguments) { awaitCancellation() } } }
            runCurrent()
            unconfined.onServerStopping()
            val resumedFailure = assertInstanceOf(McpToolException.ActionFailed::class.java, resumed.await())
            assertEquals(SERVER_STOPPED_MESSAGE, resumedFailure.message)
        }
}
