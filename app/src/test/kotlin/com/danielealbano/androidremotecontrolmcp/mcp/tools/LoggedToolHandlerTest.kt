package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerLogRepository
import io.mockk.mockk
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("loggedToolHandler")
class LoggedToolHandlerTest {
    private val request = mockk<CallToolRequest>()

    private class RecordingToolCallIndicator : ToolCallIndicator {
        val events = mutableListOf<String>()

        override fun onToolCallStarted(toolName: String) {
            events += "started:$toolName"
        }

        override fun onToolCallFinished(toolName: String) {
            events += "finished:$toolName"
        }

        override fun setEnabled(enabled: Boolean) {
            events += "enabled:$enabled"
        }
    }

    private class CountingToolUsageRecorder(
        private val failure: Exception? = null,
    ) : ToolUsageRecorder {
        var successes = 0

        override fun onToolCallSucceeded() {
            successes++
            failure?.let { throw it }
        }
    }

    private val ok = CallToolResult(content = listOf(TextContent(text = "ok")))

    @Test
    fun `success logs empty message with duration`() =
        runTest {
            val recorder = RecordingServerLogRepository()
            val handler =
                loggedToolHandler(recorder, "tap") {
                    CallToolResult(content = listOf(TextContent(text = "ok")))
                }

            handler(request)

            val entry = recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single()
            assertEquals("", entry.message)
            assertEquals("tap", entry.toolName)
            assertTrue((entry.durationMs ?: -1L) >= 0L)
        }

    @Test
    fun `tool invocation shows and hides the visual indicator`() =
        runTest {
            val indicator = RecordingToolCallIndicator()
            val handler =
                loggedToolHandler(RecordingServerLogRepository(), "tap", indicator) {
                    assertEquals(listOf("started:tap"), indicator.events)
                    CallToolResult(content = listOf(TextContent(text = "ok")))
                }

            handler(request)

            assertEquals(listOf("started:tap", "finished:tap"), indicator.events)
        }

    @Test
    fun `only requested screenshots on fresh screen reads change the indicator and never the logged name`() =
        runTest {
            val boolean = "include_screenshot"
            val activeSchema = JsonObject(mapOf(boolean to JsonObject(emptyMap())))
            val cases =
                listOf(
                    Triple(activeSchema, emptyMap(), false),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive(false)), false),
                    // Strings parse as GetScreenStateHandler parses them, so "true" takes a screenshot
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive("true")), true),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive("false")), false),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive("yes")), false),
                    Triple(activeSchema, mapOf(boolean to JsonNull), false),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive(1)), false),
                    Triple(activeSchema, mapOf(boolean to JsonObject(emptyMap())), false),
                    Triple(activeSchema, mapOf(boolean to JsonArray(emptyList())), false),
                    Triple(
                        activeSchema,
                        mapOf(boolean to JsonPrimitive(true), "cursor" to JsonPrimitive("key.2")),
                        false,
                    ),
                    Triple(
                        activeSchema,
                        mapOf(boolean to JsonPrimitive(true), "cursor" to JsonObject(emptyMap())),
                        false,
                    ),
                    Triple(JsonObject(emptyMap()), mapOf(boolean to JsonPrimitive(true)), false),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive(true)), true),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive(true), "cursor" to JsonNull), true),
                    Triple(activeSchema, mapOf(boolean to JsonPrimitive(true), "cursor" to JsonPrimitive(" ")), true),
                )
            for ((properties, arguments, captures) in cases) {
                val tool = "get_screen_state"
                val indicator = RecordingToolCallIndicator()
                val recorder = RecordingServerLogRepository()
                val call = CallToolRequest(CallToolRequestParams(name = tool, arguments = JsonObject(arguments)))
                val displayIndicator = indicator.forToolCall(tool, properties, call)
                loggedToolHandler(recorder, tool, displayIndicator) { ok }(call)
                val label = if (captures) SCREEN_STATE_SCREENSHOT_INDICATOR else tool
                assertEquals(listOf("started:$label", "finished:$label"), indicator.events, arguments.toString())
                assertEquals(tool, recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single().toolName)
            }
        }

    @Test
    fun `same-name overlapping app opens keep the correct packages only in the indicator`() =
        runTest {
            val actions = mutableListOf<String?>()
            val delegate =
                object : ToolCallIndicator {
                    override fun onToolCallStarted(
                        toolName: String,
                        appTarget: ToolCallAppTarget?,
                    ) {
                        actions += appTarget?.packageId
                    }

                    override fun onToolCallStarted(toolName: String) = Unit

                    override fun onToolCallFinished(toolName: String) {
                        actions += null
                    }
                }
            val indicator = ReferenceCountedToolCallIndicator(delegate)
            val schema = JsonObject(mapOf("package_id" to JsonObject(emptyMap())))
            val log = RecordingServerLogRepository()
            val packages = listOf("com.example.calculator", "com.example.settings")
            val completions = List(packages.size) { CompletableDeferred<Unit>() }
            val tool = OpenAppHandler.TOOL_NAME

            val jobs =
                packages.mapIndexed { index, packageId ->
                    val args = JsonObject(mapOf("package_id" to JsonPrimitive(packageId)))
                    val call = CallToolRequest(CallToolRequestParams(name = tool, arguments = args))
                    val action = indicator.forToolCall(tool, schema, call)
                    launch {
                        loggedToolHandler(log, tool, action) {
                            completions[index].await()
                            ok
                        }(call)
                    }
                }
            advanceTimeBy(1)

            completions[0].complete(Unit)
            jobs[0].join()
            assertEquals(packages, actions)

            completions[1].complete(Unit)
            jobs[1].join()
            assertEquals(packages + listOf(null), actions)
            val logged = log.ofType(ServerLogEntry.Type.TOOL_CALL)
            assertEquals(listOf(tool, tool), logged.map { it.toolName })
            assertTrue(logged.all { it.message.isEmpty() })
        }

    @Test
    fun `two calls opening the same app are still distinct`() {
        val events = mutableListOf<String>()
        val indicator =
            ReferenceCountedToolCallIndicator(
                object : ToolCallIndicator {
                    override fun onToolCallStarted(toolName: String) {
                        events += "started:$toolName"
                    }

                    override fun onToolCallFinished(toolName: String) {
                        events += "finished:$toolName"
                    }
                },
            )
        val first = ToolCallAppTarget("com.example.calculator")
        val last = ToolCallAppTarget("com.example.calculator")
        indicator.onToolCallStarted("open_app", first)
        indicator.onToolCallStarted("tap")
        indicator.onToolCallStarted("open_app", last)
        indicator.onToolCallFinished("open_app", first)

        assertEquals(listOf("started:open_app", "started:tap", "started:open_app"), events)

        indicator.onToolCallFinished("open_app", last)
        indicator.onToolCallFinished("tap")

        assertEquals(
            listOf("started:open_app", "started:tap", "started:open_app", "started:tap", "finished:tap"),
            events,
        )
    }

    @Test
    fun `thrown tool invocation still hides the visual indicator`() =
        runTest {
            val indicator = RecordingToolCallIndicator()
            val handler =
                loggedToolHandler(RecordingServerLogRepository(), "tap", indicator) {
                    throw McpToolException.InvalidParams("boom")
                }

            runCatching { handler(request) }

            assertEquals(listOf("started:tap", "finished:tap"), indicator.events)
        }

    @Test
    fun `overlapping calls keep the visual indicator visible until the last call finishes`() {
        val delegate = RecordingToolCallIndicator()
        val indicator = ReferenceCountedToolCallIndicator(delegate)

        indicator.onToolCallStarted("tap")
        indicator.onToolCallStarted("swipe")
        indicator.onToolCallFinished("tap")
        assertEquals(listOf("started:tap", "started:swipe"), delegate.events)

        indicator.onToolCallFinished("swipe")
        assertEquals(listOf("started:tap", "started:swipe", "finished:swipe"), delegate.events)
    }

    @Test
    fun `finishing newest overlapping call restores the previous tool name`() {
        val delegate = RecordingToolCallIndicator()
        val indicator = ReferenceCountedToolCallIndicator(delegate)

        indicator.onToolCallStarted("tap")
        indicator.onToolCallStarted("swipe")
        indicator.onToolCallFinished("swipe")

        assertEquals(listOf("started:tap", "started:swipe", "started:tap"), delegate.events)
        indicator.onToolCallFinished("tap")
        assertEquals(
            listOf("started:tap", "started:swipe", "started:tap", "finished:tap"),
            delegate.events,
        )
    }

    @Test
    fun `set enabled is serialized with tool transitions`() {
        val delegate = RecordingToolCallIndicator()
        val indicator = ReferenceCountedToolCallIndicator(delegate)

        indicator.onToolCallStarted("tap")
        indicator.setEnabled(false)
        indicator.onToolCallFinished("tap")

        assertEquals(
            listOf("started:tap", "enabled:false", "finished:tap"),
            delegate.events,
        )
    }

    @Test
    fun `indicator failures never change tool execution or logging`() =
        runTest {
            val recorder = RecordingServerLogRepository()
            var executed = false
            val throwingIndicator =
                object : ToolCallIndicator {
                    override fun onToolCallStarted(toolName: String) = error("start failed")

                    override fun onToolCallFinished(toolName: String) = error("finish failed")
                }
            val handler =
                loggedToolHandler(recorder, "tap", throwingIndicator) {
                    executed = true
                    CallToolResult(content = listOf(TextContent(text = "ok")))
                }

            val result = handler(request)

            assertTrue(executed)
            assertTrue(result.isError != true)
            assertEquals("tap", recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single().toolName)
        }

    @Test
    fun `isError result logs the constant failed marker`() =
        runTest {
            val recorder = RecordingServerLogRepository()
            val handler =
                loggedToolHandler(recorder, "tap") {
                    CallToolResult(content = listOf(TextContent(text = "secret 500 detail")), isError = true)
                }

            handler(request)

            val entry = recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single()
            assertEquals("failed", entry.message)
            assertTrue(!entry.message.contains("500"))
        }

    @Test
    fun `thrown McpToolException logs failed marker and propagates`() =
        runTest {
            val recorder = RecordingServerLogRepository()
            val handler =
                loggedToolHandler(recorder, "tap") {
                    throw McpToolException.InvalidParams("boom 500")
                }

            val error = runCatching { handler(request) }.exceptionOrNull()

            assertTrue(error is McpToolException.InvalidParams)
            val entry = recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single()
            assertEquals("failed", entry.message)
            assertTrue(!entry.message.contains("500"))
        }

    @Test
    fun `cancelled invocation logs the constant cancelled marker`() =
        runTest {
            val recorder = RecordingServerLogRepository()
            val handler =
                loggedToolHandler(recorder, "tap") {
                    delay(10_000)
                    CallToolResult(content = listOf(TextContent(text = "late")))
                }

            val job = launch { handler(request) }
            advanceTimeBy(100)
            job.cancelAndJoin()

            val entry = recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single()
            assertEquals("cancelled", entry.message)
            assertEquals("tap", entry.toolName)
        }

    @Test
    fun `cancelled invocation logs the cancelled marker even when the tool turns the cancellation into a result`() =
        runTest {
            val recorder = RecordingServerLogRepository()
            val handler =
                loggedToolHandler(recorder, "tap") {
                    val waited = runCatching { delay(10_000) }
                    CallToolResult(content = listOf(TextContent(text = "gave up")), isError = waited.isFailure)
                }

            val job = launch { handler(request) }
            advanceTimeBy(100)
            job.cancelAndJoin()

            val entry = recorder.ofType(ServerLogEntry.Type.TOOL_CALL).single()
            assertEquals("cancelled", entry.message)
            assertEquals("tap", entry.toolName)
        }

    @Test
    fun `success tells the usage recorder once`() =
        runTest {
            val usage = CountingToolUsageRecorder()
            val handler = loggedToolHandler(RecordingServerLogRepository(), "tap", ToolCallIndicator.NONE, usage) { ok }

            handler(request)

            assertEquals(1, usage.successes)
        }

    @Test
    fun `isError result does not tell the usage recorder`() =
        runTest {
            val usage = CountingToolUsageRecorder()
            val handler =
                loggedToolHandler(RecordingServerLogRepository(), "tap", ToolCallIndicator.NONE, usage) {
                    CallToolResult(content = listOf(TextContent(text = "no")), isError = true)
                }

            handler(request)

            assertEquals(0, usage.successes)
        }

    @Test
    fun `thrown exception does not tell the usage recorder`() =
        runTest {
            val usage = CountingToolUsageRecorder()
            val handler =
                loggedToolHandler(RecordingServerLogRepository(), "tap", ToolCallIndicator.NONE, usage) {
                    throw McpToolException.InvalidParams("boom")
                }

            val error = runCatching { handler(request) }.exceptionOrNull()

            assertTrue(error is McpToolException.InvalidParams)
            assertEquals(0, usage.successes)
        }

    @Test
    fun `cancelled invocation does not tell the usage recorder`() =
        runTest {
            val usage = CountingToolUsageRecorder()
            val handler =
                loggedToolHandler(RecordingServerLogRepository(), "tap", ToolCallIndicator.NONE, usage) {
                    delay(10_000)
                    ok
                }

            val job = launch { handler(request) }
            advanceTimeBy(100)
            job.cancelAndJoin()

            assertEquals(0, usage.successes)
        }

    @Test
    fun `call cancelled by the client does not tell the usage recorder`() =
        runTest {
            val usage = CountingToolUsageRecorder()
            val handler =
                loggedToolHandler(RecordingServerLogRepository(), "tap", ToolCallIndicator.NONE, usage) {
                    CANCELLED_BY_CLIENT_RESULT
                }

            handler(request)

            assertEquals(0, usage.successes)
        }

    @Test
    fun `usage recorder failures never change tool execution or logging`() =
        runTest {
            val log = RecordingServerLogRepository()
            val usage = CountingToolUsageRecorder(failure = IllegalStateException("recorder down"))
            val handler = loggedToolHandler(log, "tap", ToolCallIndicator.NONE, usage) { ok }

            val result = handler(request)

            assertEquals(ok, result)
            assertEquals(1, usage.successes)
            assertEquals("", log.ofType(ServerLogEntry.Type.TOOL_CALL).single().message)
        }
}
