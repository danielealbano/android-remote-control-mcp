package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.Manifest
import android.content.Context
import com.danielealbano.androidremotecontrolmcp.data.model.CallContact
import com.danielealbano.androidremotecontrolmcp.data.model.CallParty
import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.testutil.PrivacyToolTestDoubles
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import io.mockk.Runs
import io.mockk.coEvery
import androidx.core.content.ContextCompat
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class SmsEventListenerTest {
    private val parties = mockk<CallPartyResolver>()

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
            coEvery { parties.resolve(listOf("123"), true) } returns
                listOf(CallParty("protected", CallContact(19, "safe")))
            coEvery { gate.text("one two", "sms_body") } returns "redacted"
            val parts = listOf(SmsPart("123", "one "), SmsPart("123", "two"))
            val event = requireNotNull(smsEvent(parts, 7, 1, gate, parties))
            assertEquals("sms", event.type)
            assertEquals(
                "safe",
                event.data.jsonObject["contact"]!!
                    .jsonObject["displayName"]!!
                    .jsonPrimitive.content,
            )
            assertEquals(
                "7",
                event.data.jsonObject["accountId"]!!
                    .jsonPrimitive.content,
            )
            Instant.parse(event.timestamp)
            val data =
                event.data.jsonObject
                    .filterKeys { it != "contact" }
                    .mapValues { it.value.jsonPrimitive.content }
            assertEquals("received", data["eventType"])
            assertEquals("redacted", data["body"])
            assertEquals("protected", data["number"])
            assertEquals("7", data["accountId"])
            assertEquals("1", data["simSlot"])
        }

    @Test
    fun `drops incomplete mixed and empty messages`() =
        runTest {
            val gate = PrivacyToolTestDoubles.passthroughGate()
            val one = SmsPart("123", "part")
            assertNull(smsEvent(emptyList(), null, null, gate, parties))
            assertNull(smsEvent(listOf(one, one.copy(body = null)), null, null, gate, parties))
            assertNull(smsEvent(listOf(one, one.copy(number = "456")), null, null, gate, parties))
            assertNull(smsEvent(listOf(one.copy(body = "")), null, null, gate, parties))
        }

    @Test
    fun `privacy failure never falls back to plaintext`() =
        runTest {
            val gate = mockk<PrivacyToolGate>()
            coEvery { parties.resolve(listOf("123"), true) } returns
                listOf(CallParty("protected", CallContact(19, "safe")))
            coEvery { gate.text(any(), any()) } throws McpToolException.PrivacyModeUnavailable("unavailable")
            mockkObject(Logger)
            try {
                every { Logger.w(any(), any(), any()) } just Runs
                assertNull(smsEvent(listOf(SmsPart("123", "text")), null, null, gate, parties))
                verify { Logger.w(any(), "Privacy Mode unavailable, dropping SMS event", null) }
            } finally {
                unmockkObject(Logger)
            }
        }

    @Test
    fun `starts and stops exactly once per registration and requires a system SMS broadcast`() =
        runTest {
            val context = mockk<Context>(relaxed = true)
            val listener = SmsEventListener(context, mockk(), this, mockk(), parties)
            listener.stop()
            repeat(2) {
                listener.start()
                listener.start()
                listener.stop()
                listener.stop()
            }
            verify(exactly = 2) {
                ContextCompat.registerReceiver(
                    context,
                    listener,
                    any(),
                    Manifest.permission.BROADCAST_SMS,
                    null,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                context.unregisterReceiver(listener)
            }
        }
}
