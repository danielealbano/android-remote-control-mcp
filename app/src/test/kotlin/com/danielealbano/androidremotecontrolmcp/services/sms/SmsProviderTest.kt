package com.danielealbano.androidremotecontrolmcp.services.sms

import android.app.Activity
import android.telephony.SmsManager
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SmsProviderTest {
    private val request = SmsRequest("+1 (555) 555-0101", "body")
    private val calls = mockk<CallsManager>()
    private val platform =
        mockk<SmsPlatform> {
            every { isGranted() } returns true
            every { isMessagingSupported() } returns true
            every { canSelectAccount() } returns true
            every { defaultAccountId() } returns 2
        }
    private val submission =
        mockk<PreparedSms>(relaxUnitFun = true) {
            every { parts } returns 2
        }

    private fun TestScope.provider() = SmsProviderImpl(platform, calls, StandardTestDispatcher(testScheduler))

    @Test
    fun `default SIM needs no Calls grant and all distinct parts must succeed`() =
        runTest {
            every { platform.canSelectAccount() } returns false
            every { platform.prepare(request, 2) } returns submission
            every { submission.submit(any()) } answers {
                val sent = firstArg<(SmsPartResult) -> Unit>()
                sent(SmsPartResult(1, null, null))
                sent(SmsPartResult(1, null, "duplicate"))
                sent(SmsPartResult(0, 42, null))
            }
            assertEquals(SmsSendResult("sent", 2, 42), provider().send(request) { true })
            verify(exactly = 1) { submission.close() }
            coVerify(exactly = 0) { calls.listAccounts() }
        }

    @Test
    fun `verified SIM and delivery preference reach Android and one failed part fails the whole SMS`() =
        runTest {
            val selected = request.copy(accountId = 4, deliveryReport = true)
            coEvery { calls.listAccounts() } returns Result.success(listOf(SimAccount(4, 0, "A", "B", true, "1", "c")))
            every { platform.prepare(selected, 4) } returns submission
            every { submission.submit(any()) } answers {
                val sent = firstArg<(SmsPartResult) -> Unit>()
                sent(SmsPartResult(0, null, "No service"))
                sent(SmsPartResult(1, 23, null))
            }
            assertEquals(SmsSendResult("failed", 2, 23, "No service"), provider().send(selected) { true })
            verify(exactly = 0) { platform.defaultAccountId() }
        }

    @Test
    fun `never fall back for an unknown or overflowing account or a missing grant`() =
        runTest {
            coEvery { calls.listAccounts() } returns Result.success(listOf(SimAccount(2, 0, "A", "B", true, "1", "c")))
            val provider = provider()
            for (id in listOf(5L, 4_294_967_298L)) {
                val error = runCatching { provider.send(request.copy(accountId = id)) { true } }.exceptionOrNull()
                assertInstanceOf(CallsError.AccountNotFound::class.java, error)
            }
            every { platform.canSelectAccount() } returns false
            val denied = runCatching { provider.send(request.copy(accountId = 2)) { true } }.exceptionOrNull()
            assertInstanceOf(McpToolException.PermissionDenied::class.java, denied)
            verify(exactly = 0) { platform.defaultAccountId() }
            verify(exactly = 0) { platform.prepare(any(), any()) }
        }

    @Test
    fun `no default SIM or no messaging feature prevents sending`() =
        runTest {
            every { platform.defaultAccountId() } returns -1
            val provider = provider()
            assertInstanceOf(
                McpToolException.ActionFailed::class.java,
                runCatching { provider.send(request) { true } }.exceptionOrNull(),
            )
            every { platform.isMessagingSupported() } returns false
            every { platform.defaultAccountId() } returns 2
            assertInstanceOf(
                McpToolException.ActionFailed::class.java,
                runCatching { provider.send(request) { true } }.exceptionOrNull(),
            )
            verify(exactly = 0) { platform.prepare(any(), any()) }
        }

    @Test
    fun `revoking the group blocks both query and send`() =
        runTest {
            every { platform.isGranted() } returns false
            val provider = provider()
            val query = runCatching { provider.query(SmsFilter(), 1, 0) }.exceptionOrNull()
            val send = runCatching { provider.send(request) { true } }.exceptionOrNull()
            assertInstanceOf(McpToolException.PermissionDenied::class.java, query)
            assertInstanceOf(McpToolException.PermissionDenied::class.java, send)
            verify(exactly = 0) { platform.query(any(), any(), any()) }
            verify(exactly = 0) { platform.prepare(any(), any()) }
        }

    @Test
    fun `timeout after only one part is pending and releases callbacks`() =
        runTest {
            every { platform.prepare(request, 2) } returns submission
            every { submission.submit(any()) } answers {
                firstArg<(SmsPartResult) -> Unit>()(SmsPartResult(1, null, null))
            }
            assertEquals(SmsSendResult("pending", 2), provider().send(request) { true })
            assertEquals(10_000L, testScheduler.currentTime)
            verify(exactly = 1) { submission.close() }
        }

    @Test
    fun `zero wait returns pending immediately even if the callback is synchronous`() =
        runTest {
            val tracker = SmsSendTracker(1)
            tracker.accept(SmsPartResult(0, 12, null))
            assertEquals(SmsSendResult("pending", 1), tracker.await(0))
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun `a known failure survives a missing callback`() =
        runTest {
            val tracker = SmsSendTracker(2)
            tracker.accept(SmsPartResult(0, 9, "Radio off"))
            assertEquals(SmsSendResult("failed", 2, 9, "Radio off"), tracker.await(1))
        }

    @Test
    fun `aborting before submission releases resources without sending`() =
        runTest {
            every { platform.prepare(request, 2) } returns submission
            val error = runCatching { provider().send(request) { false } }.exceptionOrNull()
            assertInstanceOf(CancellationException::class.java, error)
            verify(exactly = 0) { submission.submit(any()) }
            verify(exactly = 1) { submission.close() }
        }

    @Test
    fun `a platform exception is sanitized and releases callbacks`() =
        runTest {
            every { platform.prepare(request, 2) } returns submission
            every { submission.submit(any()) } throws IllegalArgumentException("secret")
            val error = runCatching { provider().send(request) { true } }.exceptionOrNull()
            assertInstanceOf(McpToolException.ActionFailed::class.java, error)
            assertTrue("secret" !in error?.message.orEmpty())
            verify(exactly = 1) { submission.close() }
        }

    @Test
    fun `Android result and modem error are preserved`() {
        assertNull(smsFailure(Activity.RESULT_OK, null))
        assertTrue(smsFailure(SmsManager.RESULT_ERROR_NO_SERVICE, null)!!.contains("No service"))
        assertEquals("SMS failed (Android result 987), errorCode 44", smsFailure(987, 44))
    }
}
