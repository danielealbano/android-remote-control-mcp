package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CallActionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.mcp.KEY_REUSED_MESSAGE
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val CONFIRM_MESSAGE = "confirm: must be true, set ONLY after the user explicitly asked for this"

@DisplayName("Call action tools")
class CallActionToolsTest {
    private fun place(
        key: String? = "k1",
        number: String = "+15555550100",
        extra: Map<String, JsonElement> = emptyMap(),
    ): JsonObject =
        JsonObject(
            buildJsonObject {
                key?.let { put("idempotency_key", it) }
                put("number", number)
                put("confirm", true)
            } + extra,
        )

    private fun CallToolFixture.placeReturns(status: CallActionStatus) {
        coEvery { manager.placeCall(any(), any(), any(), any()) } answers {
            arg<() -> Boolean>(3).invoke()
            Result.success(status)
        }
    }

    @Test
    fun params() =
        runTest {
            val tools = CallToolFixture(this)
            tools.placeReturns(CallActionStatus.DIALING)

            tools.call(CallToolNames.PLACE, place("k0", extra = mapOf("account_id" to JsonPrimitive(2))))
            coVerify { tools.manager.placeCall("+15555550100", 2L, false, any()) }

            listOf(
                place("k1", number = "  ") to "number: must not be blank",
                place("k2", extra = mapOf("speaker" to JsonPrimitive("yes"))) to "speaker: expected a boolean",
                place("k3", extra = mapOf("account_id" to JsonPrimitive(0))) to
                    "account_id: expected an integer greater than 0",
                place("k4", extra = mapOf("account_id" to JsonPrimitive("1"))) to
                    "account_id: expected an integer greater than 0",
            ).forEach { (arguments, message) ->
                val error = tools.failure(CallToolNames.PLACE, arguments)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }

            // Compared as a Long: above Int.MAX_VALUE it reaches the manager, which finds no such SIM
            val big = Int.MAX_VALUE.toLong() + 2
            coEvery { tools.manager.placeCall(any(), big, any(), any()) } returns
                Result.failure(CallsError.AccountNotFound())
            val bigAccount = place("k5", extra = mapOf("account_id" to JsonPrimitive(big)))
            val error = tools.failure(CallToolNames.PLACE, bigAccount)
            val notFound = assertInstanceOf(McpToolException.ActionFailed::class.java, error)
            assertEquals("account_id not found", notFound.message)
        }

    @Test
    fun `confirm must be the boolean true`() =
        runTest {
            val tools = CallToolFixture(this)
            val refusals =
                listOf(
                    buildJsonObject { put("confirm", false) } to CONFIRM_MESSAGE,
                    buildJsonObject { } to CONFIRM_MESSAGE,
                    buildJsonObject { put("confirm", "true") } to "confirm: expected a boolean",
                    buildJsonObject { put("confirm", JsonNull) } to "confirm: must not be null",
                )
            listOf(CallToolNames.ANSWER, CallToolNames.REJECT, CallToolNames.END).forEach { name ->
                refusals.forEach { (arguments, message) ->
                    val error = tools.failure(name, arguments)
                    assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
                }
            }
            refusals.forEachIndexed { index, (arguments, message) ->
                val keyed = JsonObject(arguments + place("p$index").filterKeys { it != "confirm" })
                val error = tools.failure(CallToolNames.PLACE, keyed)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }
            coVerify(exactly = 0) { tools.manager.answer() }
            coVerify(exactly = 0) { tools.manager.reject() }
            coVerify(exactly = 0) { tools.manager.end() }
            coVerify(exactly = 0) { tools.manager.placeCall(any(), any(), any(), any()) }
        }

    @Test
    fun `place call is keyed`() =
        runTest {
            val tools = CallToolFixture(this)
            tools.placeReturns(CallActionStatus.DIALING)

            listOf(
                place(key = null) to "idempotency_key: required",
                place(key = "") to "idempotency_key: must be 1 to 200 characters",
                place(key = "k".repeat(201)) to "idempotency_key: must be 1 to 200 characters",
            ).forEach { (arguments, message) ->
                val error = tools.failure(CallToolNames.PLACE, arguments)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }

            val phone =
                tools.pseudonyms.placeholderFor("+15555550101", PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)
            val first = tools.call(CallToolNames.PLACE, place("k1", number = phone))
            coVerify { tools.manager.placeCall("+15555550101", null, false, any()) }
            assertEquals("""{"status":"dialing"}""", firstLineOf(first))

            // The recorded result answers the retry without a second call, even once the placeholder is gone
            tools.pseudonyms.clear()
            assertEquals(firstLineOf(first), firstLineOf(tools.call(CallToolNames.PLACE, place("k1", number = phone))))
            coVerify(exactly = 1) { tools.manager.placeCall(any(), any(), any(), any()) }

            val reused = tools.failure(CallToolNames.PLACE, place("k1", number = "+15555550102"))
            val reusedError = assertInstanceOf(McpToolException.InvalidParams::class.java, reused)
            assertEquals(KEY_REUSED_MESSAGE, reusedError.message)
        }

    @Test
    fun results() =
        runTest {
            val tools = CallToolFixture(this)
            val hints =
                mapOf(
                    CallActionStatus.REQUESTED_BUSY to
                        "A call was already in progress: Android may have held, refused or queued the new call. " +
                        "Check with android_get_call_state.",
                    CallActionStatus.REQUESTED_NO_START to
                        "Android accepted the request but no call started: the phone may be waiting for the user " +
                        "(for example the SIM choice or an emergency number) or the call failed. Check with " +
                        "android_get_call_state.",
                )
            hints.entries.forEachIndexed { index, (status, hint) ->
                tools.placeReturns(status)
                val result = tools.call(CallToolNames.PLACE, place("r$index"))
                assertEquals(
                    buildJsonObject {
                        put("status", "requested")
                        put("hint", hint)
                    }.toString(),
                    firstLineOf(result),
                )
            }

            val confirm = buildJsonObject { put("confirm", true) }
            coEvery { tools.manager.answer() } returns Result.success(CallActionStatus.REQUESTED_NOT_ACTIVE)
            assertEquals(
                """{"status":"requested","hint":"Android accepted the request but the call is not active yet. """ +
                    """Check with android_get_call_state."}""",
                firstLineOf(tools.call(CallToolNames.ANSWER, confirm)),
            )
            coEvery { tools.manager.answer() } returns Result.success(CallActionStatus.ANSWERED)
            assertEquals("""{"status":"answered"}""", firstLineOf(tools.call(CallToolNames.ANSWER, confirm)))
            coEvery { tools.manager.reject() } returns Result.success(CallActionStatus.REJECTED)
            assertEquals("""{"status":"rejected"}""", firstLineOf(tools.call(CallToolNames.REJECT, confirm)))
            coEvery { tools.manager.end() } returns Result.success(CallActionStatus.ENDED)
            val ended = tools.call(CallToolNames.END, confirm)
            // Server-made: no untrusted-content warning, the JSON is the whole text
            assertEquals("""{"status":"ended"}""", firstLineOf(ended))
        }

    @Test
    fun `errors map to the R11 messages`() =
        runTest {
            val tools = CallToolFixture(this)
            val confirm = buildJsonObject { put("confirm", true) }
            listOf(
                CallsError.NoRingingCall() to "No call is ringing",
                CallsError.AnotherCallInProgress() to
                    "Another call is in progress: Android would end it, not the ringing call. Use " +
                    "android_answer_call, or let the call ring",
                CallsError.NotEnded(rejecting = true) to "Android did not reject the call",
                CallsError.Refused(false, IllegalStateException("x")) to "Android refused the call action",
            ).forEach { (callsError, message) ->
                coEvery { tools.manager.reject() } returns Result.failure(callsError)
                val error = tools.failure(CallToolNames.REJECT, confirm)
                assertEquals(message, assertInstanceOf(McpToolException.ActionFailed::class.java, error).message)
                assertNull(error?.cause)
            }
            listOf(
                CallsError.CallRinging() to
                    "A call is ringing: use android_answer_call, or android_reject_call when no other call is in " +
                    "progress",
                CallsError.NoCall() to "No call in progress",
                CallsError.NotEnded(rejecting = false) to
                    "Android did not end the call (emergency and app calls cannot be ended)",
            ).forEach { (callsError, message) ->
                coEvery { tools.manager.end() } returns Result.failure(callsError)
                val error = tools.failure(CallToolNames.END, confirm)
                assertEquals(message, assertInstanceOf(McpToolException.ActionFailed::class.java, error).message)
            }
            coEvery { tools.manager.answer() } returns Result.failure(CallsError.PermissionDenied(SecurityException()))
            val denied = tools.failure(CallToolNames.ANSWER, confirm)
            val permission = assertInstanceOf(McpToolException.PermissionDenied::class.java, denied)
            assertEquals("Calls permission is not granted", permission.message)
            assertTrue(permission.cause == null)
        }
}
