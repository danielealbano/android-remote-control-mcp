package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarManager
import com.danielealbano.androidremotecontrolmcp.services.mcp.CalendarToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotRedactor
import com.danielealbano.androidremotecontrolmcp.testutil.PrivacyToolTestDoubles
import io.mockk.coEvery
import io.mockk.mockk
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertInstanceOf

/**
 * The calendar tools over a mocked [CalendarManager], a real [IdempotencyStore] on the test's scheduler, the
 * passthrough gate and a real substitutor over [pseudonyms], as [CallToolFixture] sets up the calls tools.
 */
internal class CalendarToolFixture(
    scope: TestScope,
    privacyEnabled: Boolean = false,
    limits: LimitsConfig = LimitsConfig(),
) {
    val manager = mockk<CalendarManager>()
    val pseudonyms = PseudonymStore()
    private val privacyModeManager =
        mockk<PrivacyModeManager> { coEvery { currentConfig() } returns PrivacyModeConfig(enabled = privacyEnabled) }
    private val store = IdempotencyStore(StandardTestDispatcher(scope.testScheduler))
    private val privacy =
        PrivacyToolDeps(
            PrivacyToolTestDoubles.passthroughGate(),
            PlaceholderSubstitutor(pseudonyms),
            ScreenshotRedactor(),
        )
    private val context =
        CalendarToolContext(CalendarToolDeps(manager, store, privacyModeManager), privacy, PREFIX, limits)
    private val tools = calendarReadTools(context) + calendarWriteTools(context) + calendarEventWriteTools(context)

    suspend fun call(
        name: String,
        arguments: JsonObject,
    ): CallToolResult = tools.single { it.name == name }.execute(arguments)

    /** The tool's failure, or null when it succeeded. */
    suspend fun failure(
        name: String,
        arguments: JsonObject,
    ): Throwable? = runCatching { call(name, arguments) }.exceptionOrNull()

    /** The message of the InvalidParams the tool failed with. */
    suspend fun invalid(
        name: String,
        arguments: JsonObject,
    ): String? = assertInstanceOf(McpToolException.InvalidParams::class.java, failure(name, arguments)).message
}

/** Tool arguments from plain values: strings, numbers, booleans, null, lists, maps and JSON elements. */
internal fun calendarArgs(vararg fields: Pair<String, Any?>): JsonObject =
    JsonObject(fields.associate { it.first to argumentValue(it.second) })

private fun argumentValue(value: Any?): JsonElement =
    when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is List<*> -> JsonArray(value.map(::argumentValue))
        is Map<*, *> -> JsonObject(value.entries.associate { it.key.toString() to argumentValue(it.value) })
        else -> throw IllegalArgumentException("Unsupported argument value")
    }
