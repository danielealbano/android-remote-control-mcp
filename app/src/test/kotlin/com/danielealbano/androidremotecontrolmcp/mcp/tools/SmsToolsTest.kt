package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermission
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.SmsToolDeps
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotRedactor
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsFilter
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsProvider
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsRow
import com.danielealbano.androidremotecontrolmcp.testutil.PrivacyToolTestDoubles
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmsToolsTest {
    private val provider = mockk<SmsProvider>()
    private val row = SmsRow(12, "+15555550100", 100, 1, false, 3, "private text")

    private fun TestScope.tools(): SmsTools {
        val mode = mockk<PrivacyModeManager> { coEvery { currentConfig() } returns PrivacyModeConfig(enabled = false) }
        return SmsTools(
            SmsToolDeps(provider, IdempotencyStore(StandardTestDispatcher(testScheduler)), mode),
            PrivacyToolDeps(
                PrivacyToolTestDoubles.passthroughGate(),
                PlaceholderSubstitutor(PseudonymStore()),
                ScreenshotRedactor(),
            ),
        )
    }

    private fun sendArgs(
        confirm: Boolean = true,
        number: String = "+15555550100",
        body: String = "test",
    ): JsonObject =
        buildJsonObject {
            put("number", number)
            put("body", body)
            put("subscription_id", 3)
            put("idempotency_key", "k")
            put("confirm", confirm)
        }

    @Test
    fun `read and send gates are independent`() {
        val all = OptionalToolPermission.entries.toSet()
        assertEquals(
            setOf("list_sms", "read_sms"),
            OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.SMS_READ),
        )
        assertEquals(
            setOf("send_sms"),
            OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.SMS_SEND),
        )
    }

    @Test
    fun `binds all filter values and converts time offsets`() {
        val args =
            buildJsonObject {
                put("mailbox", "inbox")
                put("unread_only", true)
                put("number", "O'Neil")
                put("from", "1970-01-01T01:00:00+01:00")
                put("to", "1970-01-01T00:00:01Z")
            }
        val filter = smsFilter(ContactArgumentReader(args))
        assertEquals(SmsFilter(null, "O'Neil", 1, true, 0, 1000), filter)
        assertTrue(filter.conditions().all { it.first.endsWith("?") && !it.first.contains("Neil") })
        assertEquals("O'Neil", filter.conditions().first().second)
    }

    @Test
    fun `listing excludes the bodies and lookahead row`() =
        runTest {
            coEvery { provider.query(SmsFilter(), 1, 2) } returns listOf(row, row.copy(number = "hidden"))
            val args =
                buildJsonObject {
                    put("limit", 1)
                    put("offset", 2)
                }
            val result = tools().list(args)
            val text = result.content.filterIsInstance<TextContent>().joinToString { it.text }
            assertTrue(text.contains("+15555550100"))
            assertTrue(text.contains("\"has_more\":true"))
            assertFalse(text.contains("private text"))
            assertFalse(text.contains("hidden"))
        }

    @Test
    fun `read uses only the requested id`() =
        runTest {
            coEvery { provider.query(SmsFilter(id = 12), 1, 0) } returns listOf(row)
            val result = tools().read(buildJsonObject { put("id", 12) })
            assertTrue(result.content.filterIsInstance<TextContent>().any { it.text.contains("private text") })
        }

    @Test
    fun `validates filters before querying`() =
        runTest {
            val sms = tools()
            val invalid =
                listOf(
                    buildJsonObject { put("limit", 101) },
                    buildJsonObject { put("offset", -1) },
                    buildJsonObject { put("mailbox", "all") },
                    buildJsonObject { put("from", "yesterday") },
                    buildJsonObject { put("unread_only", "true") },
                )
            invalid.forEach {
                val failure = runCatching { sms.list(it) }.exceptionOrNull()
                assertInstanceOf(McpToolException.InvalidParams::class.java, failure)
            }
            coVerify(exactly = 0) { provider.query(any(), any(), any()) }
        }

    @Test
    fun `never submits unconfirmed empty or multiple recipient SMS`() =
        runTest {
            val sms = tools()
            listOf(sendArgs(false), sendArgs(number = "123;456"), sendArgs(body = " ")).forEach {
                val failure = runCatching { sms.send(it) }.exceptionOrNull()
                assertInstanceOf(McpToolException.InvalidParams::class.java, failure)
            }
            coVerify(exactly = 0) { provider.send(any(), any(), any(), any()) }
        }

    @Test
    fun `same key submits once and refuses different content`() =
        runTest {
            val sms = tools()
            coEvery { provider.send("+15555550100", "test", 3, any()) } answers {
                assertTrue(arg<() -> Boolean>(3).invoke())
                2
            }
            val result = sms.send(sendArgs())
            assertEquals(result, sms.send(sendArgs()))
            val failure = runCatching { sms.send(sendArgs(body = "changed")) }.exceptionOrNull()
            assertInstanceOf(McpToolException.InvalidParams::class.java, failure)
            coVerify(exactly = 1) { provider.send(any(), any(), any(), any()) }
        }

    @Test
    fun `a platform error after submission does not cause a second send`() =
        runTest {
            val sms = tools()
            coEvery { provider.send(any(), any(), any(), any()) } answers {
                assertTrue(arg<() -> Boolean>(3).invoke())
                throw McpToolException.ActionFailed("unknown outcome")
            }
            repeat(2) {
                val failure = runCatching { sms.send(sendArgs()) }.exceptionOrNull()
                assertInstanceOf(McpToolException.ActionFailed::class.java, failure)
            }
            coVerify(exactly = 1) { provider.send(any(), any(), any(), any()) }
        }
}
