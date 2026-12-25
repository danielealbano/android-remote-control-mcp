package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermission
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.SmsToolDeps
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotRedactor
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsFilter
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsProvider
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsRequest
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsRow
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsSendResult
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

    private val gate = PrivacyToolTestDoubles.passthroughGate()
    private val store = PseudonymStore()

    private fun TestScope.tools(
        enabled: Boolean = false,
        limits: LimitsConfig = LimitsConfig(),
    ): SmsTools {
        val mode = mockk<PrivacyModeManager> { coEvery { currentConfig() } returns PrivacyModeConfig(enabled) }
        return SmsTools(
            SmsToolDeps(provider, IdempotencyStore(StandardTestDispatcher(testScheduler)), mode, mockk()),
            PrivacyToolDeps(
                gate,
                PlaceholderSubstitutor(store),
                ScreenshotRedactor(),
            ),
            accountEnabled = true,
            prefix = "android_",
            limits = limits,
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
            put("account_id", 3)
            put("idempotency_key", "k")
            put("confirm", confirm)
        }

    @Test
    fun `all three tools need the single SMS permission`() {
        val all = OptionalToolPermission.entries.toSet()
        assertEquals(
            setOf("list_sms", "peek_sms", "send_sms"),
            OptionalToolPermissions.toolsMissingPermission(all - OptionalToolPermission.SMS),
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
        assertTrue(filter.conditions().none { it.second.contains("Neil") })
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
    fun `peek uses only the requested id`() =
        runTest {
            coEvery { provider.query(SmsFilter(id = 12), 1, 0) } returns listOf(row)
            val result = tools().peek(buildJsonObject { put("id", 12) })
            assertTrue(result.content.filterIsInstance<TextContent>().any { it.text.contains("private text") })
        }

    @Test
    fun `validates filters before querying`() =
        runTest {
            val sms = tools()
            val invalid =
                listOf(
                    buildJsonObject { put("limit", 0) },
                    buildJsonObject { put("limit", 201) },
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
    fun `never submits an unconfirmed SMS or one with a blank recipient or body`() =
        runTest {
            val sms = tools()
            listOf(sendArgs(false), sendArgs(number = " "), sendArgs(body = " ")).forEach {
                val failure = runCatching { sms.send(it) }.exceptionOrNull()
                assertInstanceOf(McpToolException.InvalidParams::class.java, failure)
            }
            coVerify(exactly = 0) { provider.send(any(), any()) }
        }

    @Test
    fun `same key submits once and refuses different content`() =
        runTest {
            val sms = tools()
            coEvery { provider.send(SmsRequest("+15555550100", "test", 3), any()) } answers {
                assertTrue(arg<() -> Boolean>(1).invoke())
                SmsSendResult("sent", 2, 4)
            }
            val result = sms.send(sendArgs())
            assertEquals(result, sms.send(sendArgs()))
            val failure = runCatching { sms.send(sendArgs(body = "changed")) }.exceptionOrNull()
            assertInstanceOf(McpToolException.InvalidParams::class.java, failure)
            coVerify(exactly = 1) { provider.send(any(), any()) }
        }

    @Test
    fun `a platform error after submission does not cause a second send`() =
        runTest {
            val sms = tools()
            coEvery { provider.send(any(), any()) } answers {
                assertTrue(arg<() -> Boolean>(1).invoke())
                throw McpToolException.ActionFailed("unknown outcome")
            }
            repeat(2) {
                val failure = runCatching { sms.send(sendArgs()) }.exceptionOrNull()
                assertInstanceOf(McpToolException.ActionFailed::class.java, failure)
            }
            coVerify(exactly = 1) { provider.send(any(), any()) }
        }

    @Test
    fun `privacy protects phone fields and the entire body separately`() =
        runTest {
            coEvery { provider.query(any(), any(), any()) } returns listOf(row)
            coEvery { gate.fields(listOf(row.number to PiiCategory.PHONE_NUMBERS)) } returns listOf("[PHONE_1]")
            coEvery { gate.text("private text", "sms_body") } returns "safe body"
            val sms = tools(enabled = true)
            val listing = sms.list(buildJsonObject { })
            val peek = sms.peek(buildJsonObject { put("id", 12) })
            for (result in listOf(listing, peek)) {
                val text = (result.content.first() as TextContent).text
                assertTrue(text.contains("[PHONE_1]"))
                assertFalse(text.contains("+15555550100") || text.contains("private text"))
            }
            assertTrue((peek.content.first() as TextContent).text.contains("safe body"))
            coVerify(exactly = 1) { gate.text(any(), any()) }
        }

    @Test
    fun `unavailable privacy fails closed for fields and body`() =
        runTest {
            coEvery { provider.query(any(), any(), any()) } returns listOf(row)
            val sms = tools(enabled = true)
            coEvery { gate.text(any(), any()) } throws McpToolException.PrivacyModeUnavailable("unavailable")
            val peek = runCatching { sms.peek(buildJsonObject { put("id", 12) }) }.exceptionOrNull()
            assertInstanceOf(McpToolException.PrivacyModeUnavailable::class.java, peek)
            coEvery { gate.fields(any()) } throws McpToolException.PrivacyModeUnavailable("unavailable")
            val list = runCatching { sms.list(buildJsonObject { }) }.exceptionOrNull()
            assertInstanceOf(McpToolException.PrivacyModeUnavailable::class.java, list)
        }

    @Test
    fun `a resolved formatted number reaches Android unchanged and unknown placeholders fail closed`() =
        runTest {
            val sms = tools(enabled = true)
            val formatted = "+1 (555) 555-0101"
            val phone = store.placeholderFor(formatted, PiiCategory.PHONE_NUMBERS, PlaceholderFormat.NUMBERED)
            coEvery { provider.send(SmsRequest(formatted, "test", 3), any()) } answers {
                assertTrue(secondArg<() -> Boolean>()())
                SmsSendResult("failed", 1, 77, "No service")
            }
            for (args in listOf(sendArgs(number = "[PHONE_9]"), sendArgs(body = "[PHONE_9]"))) {
                val failure = runCatching { sms.send(args) }.exceptionOrNull()
                assertInstanceOf(McpToolException.InvalidParams::class.java, failure)
            }
            val result = sms.send(sendArgs(number = phone))
            val text = (result.content.first() as TextContent).text
            assertTrue(text.contains("failed") && text.contains("77") && text.contains("No service"))
            coVerify(exactly = 1) { provider.send(any(), any()) }
        }

    @Test
    fun `rejects invalid wait times and a non-boolean report flag`() =
        runTest {
            val sms = tools()
            val invalid =
                listOf(
                    buildJsonObject { put("wait_seconds", -1) },
                    buildJsonObject { put("wait_seconds", 61) },
                    buildJsonObject { put("delivery_report", "yes") },
                )
            for (options in invalid) {
                val error = runCatching { sms.send(JsonObject(sendArgs() + options)) }.exceptionOrNull()
                assertInstanceOf(McpToolException.InvalidParams::class.java, error)
            }
            coVerify(exactly = 0) { provider.send(any(), any()) }
        }

    @Test
    fun `maps Android delivery statuses independently of sending`() {
        assertEquals("none", smsDelivery(-1))
        assertEquals("delivered", smsDelivery(0))
        assertEquals("pending", smsDelivery(32))
        assertEquals("failed", smsDelivery(64))
    }

    @Test
    fun `page size, body length and wait follow their limits and can be unlimited`() =
        runTest {
            val small =
                tools(
                    limits =
                        LimitsConfig(
                            values =
                                mapOf(
                                    Limit.PAGE_SIZE to 10,
                                    Limit.SMS_BODY_CHARS to 5,
                                    Limit.SMS_WAIT_SECONDS to 10,
                                ),
                        ),
                )
            coEvery { provider.query(any(), any(), any()) } returns emptyList()
            small.list(buildJsonObject { put("limit", 10) })
            coVerify { provider.query(any(), 10, 0) }
            assertEquals(
                "limit: must be 1 to 10",
                assertInstanceOf(
                    McpToolException.InvalidParams::class.java,
                    runCatching { small.list(buildJsonObject { put("limit", 11) }) }.exceptionOrNull(),
                ).message,
            )
            val tooLong = sendArgs(body = "123456")
            assertEquals(
                "body: expected 1 to 5 non-blank characters",
                assertInstanceOf(
                    McpToolException.InvalidParams::class.java,
                    runCatching { small.send(tooLong) }.exceptionOrNull(),
                ).message,
            )
            val tooLongWait =
                sendArgs().let { JsonObject(it + ("wait_seconds" to kotlinx.serialization.json.JsonPrimitive(11))) }
            assertEquals(
                "wait_seconds: expected 0 to 10",
                assertInstanceOf(
                    McpToolException.InvalidParams::class.java,
                    runCatching { small.send(tooLongWait) }.exceptionOrNull(),
                ).message,
            )

            val unlimitedTools =
                tools(
                    limits =
                        LimitsConfig(
                            unlimited =
                                setOf(Limit.PAGE_SIZE, Limit.SMS_BODY_CHARS, Limit.SMS_WAIT_SECONDS),
                        ),
                )
            coEvery { provider.query(any(), any(), any()) } returns emptyList()
            coEvery { provider.send(any(), any()) } returns SmsSendResult("sent", 1)
            unlimitedTools.list(buildJsonObject { put("limit", 100_000) })
            coVerify { provider.query(any(), 100_000, 0) }
            unlimitedTools.send(sendArgs(body = "x".repeat(500)))
        }
}
