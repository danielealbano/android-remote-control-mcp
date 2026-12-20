package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.testutil.PrivacyToolTestDoubles
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class SmsEventListenerTest {
    @Test
    fun `old settings never opt into SMS`() {
        val old = EventChannelConfig.fromJson("""{"enabled":true}""")
        assertFalse(old.smsEnabled)
        val enabled = old.copy(smsEnabled = true)
        assertEquals(enabled, EventChannelConfig.fromJson(enabled.toJson()))
    }

    @Test
    fun `redacts the full multipart text and sender before dispatch`() =
        runTest {
            val gate = mockk<PrivacyToolGate>()
            coEvery { gate.fields(any()) } returns listOf("protected")
            coEvery { gate.text("one two", "sms_body") } returns "redacted"
            val parts = listOf(SmsPart("123", "one "), SmsPart("123", "two"))
            val event = requireNotNull(smsEvent(parts, 7, 1, gate))
            assertEquals("sms", event.type)
            Instant.parse(event.timestamp)
            val data = event.data.jsonObject.mapValues { it.value.jsonPrimitive.content }
            assertEquals("received", data["eventType"])
            assertEquals("redacted", data["body"])
            assertEquals("protected", data["number"])
            assertEquals("7", data["subscriptionId"])
            assertEquals("1", data["simSlot"])
        }

    @Test
    fun `drops incomplete mixed and empty messages`() =
        runTest {
            val gate = PrivacyToolTestDoubles.passthroughGate()
            val one = SmsPart("123", "part")
            assertNull(smsEvent(emptyList(), null, null, gate))
            assertNull(smsEvent(listOf(one, one.copy(body = null)), null, null, gate))
            assertNull(smsEvent(listOf(one, one.copy(number = "456")), null, null, gate))
            assertNull(smsEvent(listOf(one.copy(body = "")), null, null, gate))
        }

    @Test
    fun `privacy failure never falls back to plaintext`() =
        runTest {
            val gate = mockk<PrivacyToolGate>()
            coEvery { gate.fields(any()) } returns listOf("protected")
            coEvery { gate.text(any(), any()) } throws McpToolException.PrivacyModeUnavailable("unavailable")
            assertNull(smsEvent(listOf(SmsPart("123", "text")), null, null, gate))
        }
}
