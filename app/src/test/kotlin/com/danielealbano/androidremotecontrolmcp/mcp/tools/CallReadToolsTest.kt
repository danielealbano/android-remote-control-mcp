package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogPage
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateKind
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateSnapshot
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.data.model.SimNumber
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

private val HOME = SimAccount(1, 0, "Home", "Carrier A", true, "1", "pkg/Service")
private val EMPTY_PAGE = CallLogPage(emptyList(), 0, false)
private const val TYPE_NAMES = "incoming|outgoing|missed|rejected|blocked|answered_elsewhere"
private const val CONFIRM_REFUSAL = "confirm: must be true, set ONLY after the user explicitly asked for this"

@DisplayName("Call read tools")
class CallReadToolsTest {
    private fun search(build: JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject(build)

    private fun types(vararg names: String): JsonObject =
        buildJsonObject {
            putJsonArray("types") { names.forEach { add(it) } }
        }

    @Test
    fun params() =
        runTest {
            val tools = CallToolFixture(this)
            coEvery { tools.manager.searchCallLog(any(), any(), any()) } returns Result.success(EMPTY_PAGE)

            tools.call(CallToolNames.SEARCH_LOG, buildJsonObject { })
            coVerify { tools.manager.searchCallLog(CallLogFilter(null, null, null, null), 50, 0) }

            val from = "2026-12-01T10:00:00+01:00"
            val to = "2026-12-02T10:00:00Z"
            tools.call(
                CallToolNames.SEARCH_LOG,
                search {
                    put("number", "+1 555 555 0100")
                    putJsonArray("types") {
                        add("missed")
                        add("rejected")
                    }
                    put("from", from)
                    put("to", to)
                    put("limit", 200)
                    put("offset", 3)
                },
            )
            val expected =
                CallLogFilter(
                    "+1 555 555 0100",
                    setOf(CallType.MISSED, CallType.REJECTED),
                    OffsetDateTime.parse(from).toInstant().toEpochMilli(),
                    OffsetDateTime.parse(to).toInstant().toEpochMilli(),
                )
            coVerify { tools.manager.searchCallLog(expected, 200, 3) }

            listOf(
                search { put("limit", 0) } to "limit: must be 1 to 200",
                search { put("limit", 201) } to "limit: must be 1 to 200",
                search { put("offset", -1) } to "offset: must be 0 or more",
                search { put("number", "  ") } to "number: must not be blank",
                search { put("from", "2026-12-01") } to "from: expected an ISO-8601 date-time with offset",
                search { put("to", "2026-12-01T10:00:00") } to "to: expected an ISO-8601 date-time with offset",
                search { put("from", "+999999999-12-31T23:59:59Z") } to "from: out of range",
                search {
                    put("from", to)
                    put("to", from)
                } to "to: must be after from",
                types() to "types: must not be empty",
                types("voicemail") to "types[0]: expected one of $TYPE_NAMES",
                types("missed", "unknown") to "types[1]: expected one of $TYPE_NAMES",
            ).forEach { (arguments, message) ->
                val error = tools.failure(CallToolNames.SEARCH_LOG, arguments)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }
            coVerify(exactly = 2) { tools.manager.searchCallLog(any(), any(), any()) }
        }

    @Test
    fun `confirm must be the boolean true`() =
        runTest {
            val tools = CallToolFixture(this)
            listOf(
                buildJsonObject { put("confirm", false) } to CONFIRM_REFUSAL,
                buildJsonObject { } to CONFIRM_REFUSAL,
                buildJsonObject { put("confirm", "true") } to "confirm: expected a boolean",
                buildJsonObject { put("confirm", JsonNull) } to "confirm: must not be null",
            ).forEach { (arguments, message) ->
                val error = tools.failure(CallToolNames.SIM_NUMBERS, arguments)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }
            coVerify(exactly = 0) { tools.manager.simNumbers() }
        }

    @Test
    fun results() =
        runTest {
            val tools = CallToolFixture(this)
            coEvery { tools.manager.listAccounts() } returns Result.success(listOf(HOME))
            coEvery { tools.manager.simNumbers() } returns Result.success(listOf(SimNumber(1, 0, null)))
            coEvery { tools.manager.callState() } returns
                Result.success(CallStateSnapshot(CallStateKind.RINGING, HOME, "+15555550100"))
            coEvery { tools.manager.searchCallLog(any(), any(), any()) } returns
                Result.success(
                    CallLogPage(
                        listOf(CallLogEntry(9, null, CallType.MISSED, 1_700_000_000_000, 0, null)),
                        0,
                        true,
                    ),
                )

            val accounts = tools.call(CallToolNames.LIST_ACCOUNTS, buildJsonObject { })
            assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(accounts))
            assertEquals(
                """{"accounts":[{"account_id":1,"sim_slot":0,"display_name":"Home","carrier_name":"Carrier A",""" +
                    """"default_for_calls":true}]}""",
                jsonOf(accounts).toString(),
            )
            val sims = tools.call(CallToolNames.SIM_NUMBERS, buildJsonObject { put("confirm", true) })
            assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(sims))
            assertEquals("""{"sims":[{"account_id":1,"sim_slot":0,"phone_number":null}]}""", jsonOf(sims).toString())
            val state = tools.call(CallToolNames.CALL_STATE, buildJsonObject { })
            assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(state))
            assertEquals(
                """{"state":"ringing","account_id":1,"sim_slot":0,"number":"+15555550100","contact":null}""",
                jsonOf(state).toString(),
            )
            val log = tools.call(CallToolNames.SEARCH_LOG, buildJsonObject { })
            assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(log))
            assertEquals(
                """{"calls":[{"call_id":9,"number":null,"type":"missed","date":"2023-11-14T22:13:20Z",""" +
                    """"duration_seconds":0,"account_id":null,"sim_slot":null,"contact":null}],"offset":0,""" +
                    """"has_more":true}""",
                jsonOf(log).toString(),
            )
        }

    @Test
    fun `errors map to the R11 messages`() =
        runTest {
            val tools = CallToolFixture(this)
            listOf(
                CallsError.PermissionDenied(SecurityException("x")) to
                    (McpToolException.PermissionDenied::class.java to "Calls permission is not granted"),
                CallsError.Refused(true, IllegalStateException("x")) to
                    (McpToolException.ActionFailed::class.java to "The phone state could not be read"),
            ).forEach { (callsError, expected) ->
                coEvery { tools.manager.callState() } returns Result.failure(callsError)
                val error = tools.failure(CallToolNames.CALL_STATE, buildJsonObject { })
                assertEquals(expected.second, assertInstanceOf(expected.first, error).message)
                assertNull(error?.cause)
            }
            coEvery { tools.manager.searchCallLog(any(), any(), any()) } returns
                Result.failure(CallsError.CallLogUnreadable(IllegalArgumentException("x")))
            val unreadable = tools.failure(CallToolNames.SEARCH_LOG, buildJsonObject { })
            val failed = assertInstanceOf(McpToolException.ActionFailed::class.java, unreadable)
            assertEquals("The call log could not be read", failed.message)
            assertNull(failed.cause)
        }

    @Test
    fun `call log limit follows the page size limit and can be unlimited`() =
        runTest {
            val small = CallToolFixture(this, limits = LimitsConfig(values = mapOf(Limit.PAGE_SIZE to 10)))
            coEvery { small.manager.searchCallLog(any(), any(), any()) } returns Result.success(EMPTY_PAGE)
            small.call(CallToolNames.SEARCH_LOG, search { put("limit", 10) })
            coVerify { small.manager.searchCallLog(any(), eq(10), any()) }
            assertEquals(
                "limit: must be 1 to 10",
                assertInstanceOf(
                    McpToolException.InvalidParams::class.java,
                    small.failure(CallToolNames.SEARCH_LOG, search { put("limit", 11) }),
                ).message,
            )

            val unlimited = CallToolFixture(this, limits = LimitsConfig(unlimited = setOf(Limit.PAGE_SIZE)))
            coEvery { unlimited.manager.searchCallLog(any(), any(), any()) } returns Result.success(EMPTY_PAGE)
            unlimited.call(CallToolNames.SEARCH_LOG, search { put("limit", 100_000) })
            coVerify { unlimited.manager.searchCallLog(any(), eq(100_000), any()) }
        }
}
