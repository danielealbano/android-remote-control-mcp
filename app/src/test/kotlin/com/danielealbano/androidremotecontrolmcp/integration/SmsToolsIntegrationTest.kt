package com.danielealbano.androidremotecontrolmcp.integration

import android.provider.ContactsContract.DisplayNameSources
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.tools.McpToolUtils
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsFilter
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsRequest
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsRow
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsSendResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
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
import org.junit.jupiter.api.Test

class SmsToolsIntegrationTest {
    private val number = "+1 555 555 0100"
    private val row = SmsRow(12, number, 100, 1, false, 3, "private text")
    private val request =
        buildJsonObject {
            put("number", number)
            put("body", "test")
            put("confirm", true)
            put("account_id", 3)
            put("wait_seconds", 0)
            put("delivery_report", true)
            put("idempotency_key", "key")
        }

    @BeforeEach
    fun setUp() = McpIntegrationTestHelper.mockAndroidLog()

    @AfterEach
    fun tearDown() = McpIntegrationTestHelper.unmockAndroidLog()

    private fun untrusted(result: CallToolResult): JsonObject {
        assertNotEquals(true, result.isError)
        val text = (result.content.first() as TextContent).text
        assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, text.substringBefore('\n'))
        return Json.parseToJsonElement(text.substringAfter('\n')).jsonObject
    }

    @Test
    fun `HTTP lists metadata and peeks at the body with optional contact`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            coEvery { deps.smsProvider.query(SmsFilter(), 50, 0) } returns listOf(row)
            coEvery { deps.smsProvider.query(SmsFilter(id = 12), 1, 0) } returns listOf(row)
            coEvery { deps.contactsManager.findByNumber(number) } returns
                Result.success(ContactMatch(7, "Ann Lee", DisplayNameSources.STRUCTURED_NAME))
            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val tools = client.listTools().tools.map { it.name }
                assertTrue(tools.containsAll(listOf("android_list_sms", "android_peek_sms", "android_send_sms")))
                val list = untrusted(client.callTool("android_list_sms", buildJsonObject { }))
                val entry =
                    list
                        .getValue("messages")
                        .jsonArray
                        .single()
                        .jsonObject
                assertFalse("body" in entry || "contact" in entry)
                assertEquals("3", entry.getValue("account_id").jsonPrimitive.content)
                assertEquals("none", entry.getValue("delivery").jsonPrimitive.content)
                val args =
                    buildJsonObject {
                        put("id", 12)
                        put("include_contact", true)
                    }
                val peek = untrusted(client.callTool("android_peek_sms", args))
                assertEquals("private text", peek.getValue("body").jsonPrimitive.content)
                assertEquals(
                    "Ann Lee",
                    peek
                        .getValue("contact")
                        .jsonObject
                        .getValue("display_name")
                        .jsonPrimitive.content,
                )
                coVerify(exactly = 1) { deps.contactsManager.findByNumber(number) }
            }
        }

    @Test
    fun `list schema and paging agree on the default and maximum page size`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            coEvery { deps.smsProvider.query(SmsFilter(), 200, 0) } returns List(201) { row.copy(id = it + 1L) }
            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val tool = client.listTools().tools.single { it.name == "android_list_sms" }
                val properties = tool.inputSchema.properties.orEmpty()
                val limit = properties.getValue("limit").jsonObject
                assertEquals(1, limit.getValue("minimum").jsonPrimitive.int)
                assertEquals(50, limit.getValue("default").jsonPrimitive.int)
                assertFalse(limit.containsKey("maximum"), "the page size limit is a setting, not a schema maximum")
                val page = untrusted(client.callTool(tool.name, buildJsonObject { put("limit", 200) }))
                assertEquals(200, page.getValue("messages").jsonArray.size)
                assertTrue(page.getValue("has_more").jsonPrimitive.boolean)
            }
        }

    @Test
    fun `HTTP retries replay a pending result with a hint and never submit twice`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            coEvery { deps.smsProvider.send(SmsRequest(number, "test", 3, 0, true), any()) } answers {
                assertTrue(secondArg<() -> Boolean>()())
                SmsSendResult("pending", 1)
            }
            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                repeat(2) {
                    val result = client.callTool("android_send_sms", request)
                    assertNotEquals(true, result.isError)
                    val json = Json.parseToJsonElement((result.content.first() as TextContent).text).jsonObject
                    assertEquals("pending", json.getValue("status").jsonPrimitive.content)
                    val hint = json.getValue("hint").jsonPrimitive.content
                    assertTrue(hint.contains("android_list_sms"))
                    assertTrue(hint.contains("sent and failed"))
                    assertTrue(hint.contains("empty result") && hint.contains("does not mean"))
                    assertTrue(hint.contains("Wait and check again") && hint.contains("check the phone"))
                }
            }
            coVerify(exactly = 1) { deps.smsProvider.send(any(), any()) }
        }

    @Test
    fun `SMS schema errors and hints refer to the same device`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            coEvery { deps.smsProvider.send(any(), any()) } throws CallsError.AccountNotFound()
            McpIntegrationTestHelper.withTestApplication(deps, deviceSlug = "work") { client, _ ->
                val tool = client.listTools().tools.single { it.name == "android_work_send_sms" }
                val properties = tool.inputSchema.properties.orEmpty()
                val account = properties.getValue("account_id").jsonObject
                val accounts = "android_work_list_phone_accounts"
                val description = account.getValue("description").jsonPrimitive.content
                assertTrue(description.contains(accounts))
                val error = client.callTool(tool.name, request)
                assertEquals(true, error.isError)
                assertTrue((error.content.first() as TextContent).text.contains(accounts))

                coEvery { deps.smsProvider.send(any(), any()) } answers {
                    assertTrue(secondArg<() -> Boolean>()())
                    SmsSendResult("pending", 1)
                }
                val pending = client.callTool(tool.name, request)
                assertNotEquals(true, pending.isError)
                assertTrue((pending.content.first() as TextContent).text.contains("android_work_list_sms"))
            }
        }

    @Test
    fun `a disabled account parameter is absent from the schema and cannot select the default SIM`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            val perms = ToolPermissionsConfig(disabledParams = mapOf("send_sms" to setOf("account_id")))
            McpIntegrationTestHelper.withTestApplication(deps, perms = perms) { client, _ ->
                val tool = client.listTools().tools.single { it.name == "android_send_sms" }
                assertFalse("account_id" in tool.inputSchema.properties.orEmpty())
                assertEquals(true, client.callTool("android_send_sms", request).isError)
            }
            coVerify(exactly = 0) { deps.smsProvider.send(any(), any()) }
        }
}
