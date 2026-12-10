package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.Context
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelEndpoint
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerService
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerStarter
import com.danielealbano.androidremotecontrolmcp.services.tunnel.TunnelManager
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterFailure
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterFlowState
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterTarget
import com.danielealbano.androidremotecontrolmcp.ui.components.ServerAction
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("RegisterViewModel")
class RegisterViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val config = MutableStateFlow(ServerConfig(tunnelEnabled = true, oauthEnabled = true))
    private val tunnel = MutableStateFlow<TunnelStatus>(TunnelStatus.Disconnected)
    private val server = MutableStateFlow<ServerStatus>(ServerStatus.Stopped)
    private val prepared = CompletableDeferred<Unit>()
    private lateinit var starter: McpServerStarter
    private lateinit var viewModel: RegisterViewModel

    private val target = RegisterTarget.GEMINI
    private val running =
        ServerStatus.Running(port = 8080, bindingAddress = "127.0.0.1", oauthEnabled = true, publicUrlOverride = "")
    private val connected =
        TunnelStatus.Connected(
            listOf(TunnelEndpoint("https://abc.d.arc-tunnel.io", valid = true)),
            TunnelProviderType.ARC_TUNNEL,
        )
    private val ready = RegisterFlowState.Ready(target, "https://abc.d.arc-tunnel.io/mcp")

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val repository = mockk<SettingsRepository>()
        every { repository.serverConfig } returns config
        val tunnelManager = mockk<TunnelManager>()
        every { tunnelManager.tunnelStatus } returns tunnel
        mockkObject(McpServerService.Companion)
        every { McpServerService.serverStatus } returns server
        mockkObject(PermissionUtils)
        every { PermissionUtils.isAccessibilityServiceEnabled(any(), any()) } returns true
        starter = mockk()
        coEvery { starter.prepare(any(), any()) } coAnswers { prepared.await() }
        viewModel = RegisterViewModel(repository, tunnelManager, starter, mockk<Context>())
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(PermissionUtils)
        unmockkObject(McpServerService.Companion)
        Dispatchers.resetMain()
    }

    @Test
    @DisplayName("a tap with a URL that can be registered is ready at once; close ends the flow")
    fun readyAtOnce() =
        runTest(testDispatcher) {
            server.value = running
            tunnel.value = connected
            viewModel.register(target)
            assertEquals(ready, viewModel.flow.value)
            viewModel.close()
            assertEquals(null, viewModel.flow.value)
        }

    @Test
    @DisplayName("yes turns OAuth on and starts the server through the starter, then waits until the URL is ready")
    fun confirmStartsThenWaits() =
        runTest(testDispatcher) {
            config.value = config.value.copy(oauthEnabled = false)
            viewModel.register(target)
            assertEquals(RegisterFlowState.Asking(target, true, ServerAction.START), viewModel.flow.value)

            viewModel.confirm()
            coVerify(exactly = 1) { starter.prepare(true, true) }
            prepared.complete(Unit)
            config.value = config.value.copy(oauthEnabled = true)
            server.value = ServerStatus.Starting
            server.value = running
            tunnel.value = TunnelStatus.Connecting
            advanceUntilIdle()
            assertEquals(RegisterFlowState.Waiting(target), viewModel.flow.value)

            tunnel.value = connected
            advanceUntilIdle()
            assertEquals(ready, viewModel.flow.value)
        }

    @Test
    @DisplayName("yes to OAuth alone turns it on without starting the server, then opens once the setting is read")
    fun confirmOauthAlone() =
        runTest(testDispatcher) {
            server.value = running
            tunnel.value = connected
            config.value = config.value.copy(oauthEnabled = false)
            viewModel.register(target)
            assertEquals(RegisterFlowState.Asking(target, true, ServerAction.NONE), viewModel.flow.value)

            viewModel.confirm()
            prepared.complete(Unit)
            advanceUntilIdle()
            coVerify(exactly = 1) { starter.prepare(true, false) }
            assertEquals(RegisterFlowState.Waiting(target), viewModel.flow.value)

            config.value = config.value.copy(oauthEnabled = true)
            advanceUntilIdle()
            assertEquals(ready, viewModel.flow.value)
        }

    @Test
    @DisplayName("the wait reads the statuses only once the starter is done: the old server's failed tunnel is ignored")
    fun waitStartsAfterPrepare() =
        runTest(testDispatcher) {
            config.value = config.value.copy(publicUrlOverride = "https://abc.d.arc-tunnel.io")
            server.value = running
            tunnel.value = TunnelStatus.Error("Listener restart failed; retrying")
            viewModel.register(target)
            assertEquals(RegisterFlowState.Asking(target, false, ServerAction.RESTART), viewModel.flow.value)

            viewModel.confirm()
            advanceUntilIdle()
            assertEquals(RegisterFlowState.Waiting(target), viewModel.flow.value)
            coVerify(exactly = 1) { starter.prepare(false, true) }

            server.value = ServerStatus.Stopped
            tunnel.value = TunnelStatus.Disconnected
            prepared.complete(Unit)
            advanceUntilIdle()
            assertEquals(RegisterFlowState.Waiting(target), viewModel.flow.value)

            server.value = running.copy(publicUrlOverride = "https://abc.d.arc-tunnel.io")
            tunnel.value = connected
            advanceUntilIdle()
            assertEquals(ready, viewModel.flow.value)
        }

    @Test
    @DisplayName("a tap while the server starts waits with no question, and a failed start ends the wait")
    fun failedStartEndsTheWait() =
        runTest(testDispatcher) {
            server.value = ServerStatus.Starting
            viewModel.register(target)
            assertEquals(RegisterFlowState.Waiting(target), viewModel.flow.value)
            coVerify(exactly = 0) { starter.prepare(any(), any()) }

            server.value = ServerStatus.Error("port in use")
            advanceUntilIdle()
            val failed = RegisterFlowState.Failed(target, RegisterFailure.ServerFailed(textAsReceived("port in use")))
            assertEquals(failed, viewModel.flow.value)
        }

    @Test
    @DisplayName("a server stopped from outside after it came up closes the flow")
    fun stoppedFromOutsideClosesTheFlow() =
        runTest(testDispatcher) {
            server.value = ServerStatus.Starting
            viewModel.register(target)
            server.value = running
            tunnel.value = TunnelStatus.Connecting
            advanceUntilIdle()
            assertEquals(RegisterFlowState.Waiting(target), viewModel.flow.value)

            server.value = ServerStatus.Stopping
            tunnel.value = TunnelStatus.Disconnected
            server.value = ServerStatus.Stopped
            advanceUntilIdle()
            assertEquals(null, viewModel.flow.value)
        }

    @Test
    @DisplayName("yes to OAuth alone after the server was stopped from outside turns OAuth on and closes the flow")
    fun oauthAloneAfterOutsideStop() =
        runTest(testDispatcher) {
            server.value = running
            tunnel.value = connected
            config.value = config.value.copy(oauthEnabled = false)
            viewModel.register(target)
            assertEquals(RegisterFlowState.Asking(target, true, ServerAction.NONE), viewModel.flow.value)

            server.value = ServerStatus.Stopped
            tunnel.value = TunnelStatus.Disconnected
            viewModel.confirm()
            prepared.complete(Unit)
            advanceUntilIdle()
            coVerify(exactly = 1) { starter.prepare(true, false) }
            assertEquals(null, viewModel.flow.value)
        }

    @Test
    @DisplayName("yes to OAuth alone with a failed tunnel turns it on, then shows the tunnel failure")
    fun oauthAloneThenFailedTunnel() =
        runTest(testDispatcher) {
            server.value = running
            tunnel.value = TunnelStatus.Error("Failed to start ngrok: ERR_NGROK_334")
            config.value = config.value.copy(oauthEnabled = false)
            viewModel.register(target)
            assertEquals(RegisterFlowState.Asking(target, true, ServerAction.NONE), viewModel.flow.value)

            viewModel.confirm()
            prepared.complete(Unit)
            config.value = config.value.copy(oauthEnabled = true)
            advanceUntilIdle()
            coVerify(exactly = 1) { starter.prepare(true, false) }
            assertEquals(RegisterFlowState.Failed(target, RegisterFailure.TunnelFailed), viewModel.flow.value)
        }

    @Test
    @DisplayName("a tap before the settings are read is ignored")
    fun tapBeforeSettingsIgnored() =
        runTest(testDispatcher) {
            val repository = mockk<SettingsRepository>()
            every { repository.serverConfig } returns MutableSharedFlow()
            val tunnelManager = mockk<TunnelManager>()
            every { tunnelManager.tunnelStatus } returns tunnel
            val unread = RegisterViewModel(repository, tunnelManager, starter, mockk<Context>())

            unread.register(target)
            assertEquals(null, unread.flow.value)
        }

    @Test
    @DisplayName("a start Android refuses ends the wait with its reason")
    fun refusedStart() =
        runTest(testDispatcher) {
            coEvery { starter.prepare(any(), any()) } throws IllegalStateException("not allowed in background")
            viewModel.register(target)
            viewModel.confirm()
            advanceUntilIdle()
            val refused = RegisterFailure.ServerFailed(textAsReceived("not allowed in background"))
            val failed = RegisterFlowState.Failed(target, refused)
            assertEquals(failed, viewModel.flow.value)
        }

    @Test
    @DisplayName("Cancel ends the wait, also while the starter runs, with no failure and nothing opened later")
    fun cancelEndsTheWait() =
        runTest(testDispatcher) {
            viewModel.register(target)
            viewModel.confirm()
            viewModel.close()
            advanceUntilIdle()
            assertEquals(null, viewModel.flow.value)

            prepared.complete(Unit)
            server.value = running
            tunnel.value = connected
            advanceUntilIdle()
            assertEquals(null, viewModel.flow.value)
        }

    @Test
    @DisplayName("without the accessibility service a needed start fails at once; a tap meanwhile is ignored")
    fun accessibilityOffAndTapIgnored() =
        runTest(testDispatcher) {
            every { PermissionUtils.isAccessibilityServiceEnabled(any(), any()) } returns false
            viewModel.register(target)
            val failed = RegisterFlowState.Failed(target, RegisterFailure.AccessibilityOff)
            assertEquals(failed, viewModel.flow.value)

            viewModel.register(RegisterTarget.CLAUDE)
            viewModel.confirm()
            assertEquals(failed, viewModel.flow.value)
            coVerify(exactly = 0) { starter.prepare(any(), any()) }
        }
}
