package com.danielealbano.androidremotecontrolmcp.integration

import android.provider.ContactsContract.DisplayNameSources
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.CallActionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogPage
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateKind
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateSnapshot
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.data.model.SimNumber
import com.danielealbano.androidremotecontrolmcp.mcp.tools.McpToolUtils
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import io.mockk.coEvery
import io.mockk.slot
import io.mockk.verify
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val ANN = "+15555550100"
private const val SECRET = "+15555550199"
private val HOME = SimAccount(1, 0, "Home", "Carrier A", true, "1", "pkg/Service")

@DisplayName("Call tools integration tests")
class CallToolsIntegrationTest {
    @BeforeEach
    fun setUp() {
        McpIntegrationTestHelper.mockAndroidLog()
    }

    @AfterEach
    fun tearDown() {
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    private fun textOf(result: CallToolResult) = (result.content.first() as TextContent).text

    private fun jsonOf(result: CallToolResult): JsonObject =
        Json
            .parseToJsonElement(textOf(result).substringAfter('\n'))
            .jsonObject

    private fun confirmed(): JsonObject = buildJsonObject { put("confirm", true) }

    private fun place(
        key: String,
        number: String,
    ): JsonObject =
        buildJsonObject {
            put("idempotency_key", key)
            put("number", number)
            put("confirm", true)
        }

    private fun stubSuccesses(manager: CallsManager) {
        coEvery { manager.listAccounts() } returns Result.success(listOf(HOME))
        coEvery { manager.simNumbers() } returns Result.success(listOf(SimNumber(1, 0, ANN)))
        coEvery { manager.callState() } returns Result.success(CallStateSnapshot(CallStateKind.IDLE, null, null))
        coEvery { manager.searchCallLog(any(), any(), any()) } returns
            Result.success(
                CallLogPage(listOf(CallLogEntry(3, ANN, CallType.INCOMING, 1_700_000_000_000, 42, HOME)), 0, false),
            )
        coEvery { manager.placeCall(any(), any(), any(), any()) } returns Result.success(CallActionStatus.DIALING)
        coEvery { manager.answer() } returns Result.success(CallActionStatus.ANSWERED)
        coEvery { manager.reject() } returns Result.success(CallActionStatus.REJECTED)
        coEvery { manager.end() } returns Result.success(CallActionStatus.ENDED)
    }

    private val reads =
        mapOf(
            "list_phone_accounts" to buildJsonObject { },
            "get_sim_phone_numbers" to confirmed(),
            "get_call_state" to buildJsonObject { },
            "search_call_log" to buildJsonObject { },
        )

    @Test
    fun `tools listed with the warning on read tools only`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            stubSuccesses(deps.callsManager)
            coEvery { deps.contactsManager.findByNumber(any()) } returns Result.success(null)
            val actions =
                mapOf(
                    "place_call" to place("l1", ANN),
                    "answer_call" to confirmed(),
                    "reject_call" to confirmed(),
                    "end_call" to confirmed(),
                )

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val listed =
                    client
                        .listTools()
                        .tools
                        .map { it.name }
                        .toSet()
                assertTrue(listed.containsAll((reads.keys + actions.keys).map { "android_$it" }), "$listed")
                reads.forEach { (tool, arguments) ->
                    val result = client.callTool(name = "android_$tool", arguments = arguments)
                    assertNotEquals(true, result.isError, "$tool: ${textOf(result)}")
                    assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, textOf(result).substringBefore('\n'), tool)
                }
                actions.forEach { (tool, arguments) ->
                    val result = client.callTool(name = "android_$tool", arguments = arguments)
                    assertNotEquals(true, result.isError, "$tool: ${textOf(result)}")
                    assertTrue(textOf(result).startsWith("{"), tool)
                }
            }
        }

    @Test
    fun `placeholders with Privacy Mode on and off`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            val number = slot<String>()
            coEvery { deps.callsManager.placeCall(capture(number), any(), any(), any()) } returns
                Result.success(CallActionStatus.DIALING)
            val phone = deps.pseudonymStore.placeholderFor(ANN, PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val known = client.callTool(name = "android_place_call", arguments = place("p1", phone))
                assertNotEquals(true, known.isError)
                assertEquals(ANN, number.captured)
                val unknown = client.callTool(name = "android_place_call", arguments = place("p2", "[PHONE_9]"))
                assertNotEquals(true, unknown.isError)
                assertEquals("[PHONE_9]", number.captured)

                McpIntegrationTestHelper.setPrivacy(
                    deps,
                    PrivacyModeConfig(enabled = true),
                    PrivacyModeStatus.Unavailable("x"),
                )
                val refused = client.callTool(name = "android_place_call", arguments = place("p3", "[PHONE_9]"))
                assertEquals(true, refused.isError)
                assertTrue(textOf(refused).contains("number: unknown placeholder"), textOf(refused))
            }
        }

    @Test
    fun `search pseudonymizes numbers and names`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            stubSuccesses(deps.callsManager)
            coEvery { deps.contactsManager.findByNumber(ANN) } returns
                Result.success(ContactMatch(7, "Ann Lee", DisplayNameSources.STRUCTURED_NAME))

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val clear = jsonOf(client.callTool(name = "android_search_call_log", arguments = buildJsonObject { }))
                val clearCall = clear.getValue("calls").jsonArray[0].jsonObject
                assertEquals(ANN, clearCall.getValue("number").jsonPrimitive.content)
                val clearName = clearCall.getValue("contact").jsonObject.getValue("display_name")
                assertEquals("Ann Lee", clearName.jsonPrimitive.content)

                McpIntegrationTestHelper.setPrivacy(
                    deps,
                    PrivacyModeConfig(enabled = true),
                    PrivacyModeStatus.Unavailable("x"),
                )
                val hidden = jsonOf(client.callTool(name = "android_search_call_log", arguments = buildJsonObject { }))
                val call = hidden.getValue("calls").jsonArray[0].jsonObject
                assertTrue(
                    call
                        .getValue("number")
                        .jsonPrimitive.content
                        .startsWith("PHONE#"),
                    "$call",
                )
                val name =
                    call
                        .getValue("contact")
                        .jsonObject
                        .getValue("display_name")
                        .jsonPrimitive.content
                assertTrue(name.startsWith("NAME#"), name)
                assertEquals("1", call.getValue("account_id").jsonPrimitive.content)
                assertEquals("0", call.getValue("sim_slot").jsonPrimitive.content)
            }
        }

    @Test
    fun `SIM fields and own number are never processed`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            stubSuccesses(deps.callsManager)
            McpIntegrationTestHelper.setPrivacy(
                deps,
                PrivacyModeConfig(enabled = true),
                PrivacyModeStatus.Unavailable("x"),
            )

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val listed = client.callTool(name = "android_list_phone_accounts", arguments = buildJsonObject { })
                val accounts = jsonOf(listed)
                val account = accounts.getValue("accounts").jsonArray[0].jsonObject
                assertEquals("Home", account.getValue("display_name").jsonPrimitive.content)
                assertEquals("Carrier A", account.getValue("carrier_name").jsonPrimitive.content)
                val sims = jsonOf(client.callTool(name = "android_get_sim_phone_numbers", arguments = confirmed()))
                assertEquals(
                    ANN,
                    sims
                        .getValue("sims")
                        .jsonArray[0]
                        .jsonObject
                        .getValue("phone_number")
                        .jsonPrimitive.content,
                )
            }
        }

    @Test
    fun `no number in logs or errors`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            coEvery { deps.callsManager.placeCall(any(), any(), any(), any()) } returns
                Result.failure(CallsError.Refused(false, IllegalStateException("tel:$SECRET")))

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_place_call", arguments = place("s1", SECRET))
                assertEquals(true, result.isError)
                assertTrue(textOf(result).contains("Android refused the call action"), textOf(result))
                assertFalse(textOf(result).contains(SECRET))
            }

            deps.serverLog.entries.forEach { assertFalse(it.message.contains(SECRET), it.message) }
            verify(exactly = 0) { Log.d(any(), match { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.i(any(), match { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.w(any<String>(), match<String> { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.w(any<String>(), match<Throwable> { it.message.orEmpty().contains(SECRET) }) }
            verify(exactly = 0) { Log.e(any(), match { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.e(any(), any(), match { it.message.orEmpty().contains(SECRET) }) }
        }
}
