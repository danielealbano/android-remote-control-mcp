package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.content.Context
import android.content.Intent
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("McpServerStarterImpl")
class McpServerStarterImplTest {
    private val status = MutableStateFlow<ServerStatus>(ServerStatus.Stopped)
    private val context = mockk<Context>(relaxed = true)
    private val repository = mockk<SettingsRepository>(relaxed = true)
    private val running =
        ServerStatus.Running(port = 8080, bindingAddress = "127.0.0.1", oauthEnabled = true, publicUrlOverride = "")

    @BeforeEach
    fun setUp() {
        mockkObject(McpServerService.Companion)
        every { McpServerService.serverStatus } returns status
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setAction(any()) } answers { self as Intent }
    }

    @AfterEach
    fun tearDown() {
        unmockkConstructor(Intent::class)
        unmockkObject(McpServerService.Companion)
    }

    private fun TestScope.starter() = McpServerStarterImpl(context, repository, UnconfinedTestDispatcher(testScheduler))

    private fun sent(action: String) = verify { anyConstructed<Intent>().setAction(action) }

    private fun notSent(action: String) = verify(exactly = 0) { anyConstructed<Intent>().setAction(action) }

    /** A server [before] the start: stopped first, and started only once it reports stopped. */
    private fun stopThenStart(before: ServerStatus) =
        runTest(UnconfinedTestDispatcher()) {
            status.value = before
            val starter = starter()
            var done = false
            launch {
                starter.prepare(enableOauth = false, start = true)
                done = true
            }
            runCurrent()
            sent(McpServerService.ACTION_STOP)
            status.value = ServerStatus.Stopping
            runCurrent()
            notSent(McpServerService.ACTION_START)
            assertFalse(done)

            status.value = ServerStatus.Stopped
            runCurrent()
            assertTrue(done)
            verifyOrder {
                anyConstructed<Intent>().setAction(McpServerService.ACTION_STOP)
                context.startForegroundService(any())
                anyConstructed<Intent>().setAction(McpServerService.ACTION_START)
                context.startForegroundService(any())
            }
            coVerify(exactly = 0) { repository.updateOauthEnabled(any()) }
        }

    @Test
    @DisplayName("a stopped server starts at once, after OAuth is turned on")
    fun stoppedStartsAfterOauth() =
        runTest(UnconfinedTestDispatcher()) {
            starter().prepare(enableOauth = true, start = true)

            coVerifyOrder {
                repository.updateOauthEnabled(true)
                anyConstructed<Intent>().setAction(McpServerService.ACTION_START)
                context.startForegroundService(any())
            }
            notSent(McpServerService.ACTION_STOP)
        }

    @Test
    @DisplayName("a running server is stopped, then started once it reports stopped")
    fun runningIsStoppedThenStarted() = stopThenStart(running)

    @Test
    @DisplayName("a starting server is stopped, then started once it reports stopped")
    fun startingIsStoppedThenStarted() = stopThenStart(ServerStatus.Starting)

    @Test
    @DisplayName("a failed server is stopped, then started once it reports stopped")
    fun failedIsStoppedThenStarted() = stopThenStart(ServerStatus.Error("port in use"))

    @Test
    @DisplayName("a server already stopping is not stopped again: the start waits for it")
    fun stoppingIsWaitedFor() =
        runTest(UnconfinedTestDispatcher()) {
            status.value = ServerStatus.Stopping
            val starter = starter()
            launch { starter.prepare(enableOauth = false, start = true) }
            runCurrent()
            notSent(McpServerService.ACTION_STOP)
            notSent(McpServerService.ACTION_START)

            status.value = ServerStatus.Stopped
            runCurrent()
            sent(McpServerService.ACTION_START)
        }

    @Test
    @DisplayName("OAuth alone is turned on without touching the server")
    fun oauthAlone() =
        runTest(UnconfinedTestDispatcher()) {
            status.value = running
            starter().prepare(enableOauth = true, start = false)

            coVerify(exactly = 1) { repository.updateOauthEnabled(true) }
            verify(exactly = 0) { context.startForegroundService(any()) }
        }

    @Test
    @DisplayName("the restart finishes even when the caller is cancelled")
    fun restartOutlivesTheCaller() =
        runTest(UnconfinedTestDispatcher()) {
            status.value = running
            val starter = starter()
            val caller = launch { starter.prepare(enableOauth = false, start = true) }
            runCurrent()
            caller.cancel()

            status.value = ServerStatus.Stopped
            runCurrent()
            sent(McpServerService.ACTION_START)
        }

    @Test
    @DisplayName("a start Android refuses after the caller is gone is logged, and crashes nothing")
    fun refusedStartWithTheCallerGone() =
        runTest(UnconfinedTestDispatcher()) {
            mockkObject(Logger)
            try {
                var calls = 0
                every { context.startForegroundService(any()) } answers {
                    // The stop goes through, the start is refused
                    if (++calls > 1) throw IllegalStateException("not allowed in background")
                    null
                }
                status.value = running
                val starter = starter()
                val caller = launch { starter.prepare(enableOauth = false, start = true) }
                runCurrent()
                caller.cancel()

                status.value = ServerStatus.Stopped
                runCurrent()
                sent(McpServerService.ACTION_START)
                verify { Logger.w(any(), match { it.contains("not allowed in background") }, any()) }
            } finally {
                unmockkObject(Logger)
            }
        }

    @Test
    @DisplayName("a start Android refuses reaches the caller")
    fun refusedStartReachesTheCaller() =
        runTest(UnconfinedTestDispatcher()) {
            every { context.startForegroundService(any()) } throws IllegalStateException("not allowed")

            val thrown = runCatching { starter().prepare(enableOauth = false, start = true) }.exceptionOrNull()
            assertTrue(thrown is IllegalStateException, thrown.toString())
            assertEquals("not allowed", thrown?.message)
        }
}
