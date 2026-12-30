package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.Context
import android.content.Intent
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.mcp.ListenerSettingsCheck
import com.danielealbano.androidremotecontrolmcp.mcp.McpListenerRules
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerService
import com.danielealbano.androidremotecontrolmcp.ui.AppScreens
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoStartOnAppOpenViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val configFlow = MutableStateFlow(ServerConfig(autoStartOnAppOpen = true))
    private val serviceStatus = MutableStateFlow<ServerStatus>(ServerStatus.Stopped)

    // The screen passes itself: only its application context may be used, never the activity
    private val activity = mockk<Context>(relaxed = true)
    private val appContext = mockk<Context>(relaxed = true)
    private val settingsRepository = mockk<SettingsRepository>()
    private val listenerRules = mockk<McpListenerRules>()
    private val appScreens = AppScreens()
    private lateinit var viewModel: AutoStartOnAppOpenViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { settingsRepository.serverConfig } returns configFlow
        every { listenerRules.check(any()) } returns ListenerSettingsCheck()
        every { activity.applicationContext } returns appContext
        mockkObject(McpServerService.Companion)
        every { McpServerService.serverStatus } returns serviceStatus
        mockkObject(PermissionUtils)
        every { PermissionUtils.isAccessibilityServiceEnabled(appContext, any()) } returns true
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setAction(any()) } answers { self as Intent }
        viewModel = newViewModel()
    }

    @AfterEach
    fun tearDown() {
        unmockkConstructor(Intent::class)
        unmockkObject(PermissionUtils)
        unmockkObject(McpServerService.Companion)
        unmockkStatic(Log::class)
        Dispatchers.resetMain()
    }

    // One per main screen, all sharing the app's AppScreens
    private fun newViewModel() =
        AutoStartOnAppOpenViewModel(
            settingsRepository,
            listenerRules,
            appScreens,
            testDispatcher,
        )

    private fun assertStarts(times: Int) {
        verify(exactly = times) { appContext.startForegroundService(any()) }
        verify(exactly = 0) { activity.startForegroundService(any()) }
        verify(exactly = times) { anyConstructed<Intent>().setAction(McpServerService.ACTION_START) }
    }

    @Test
    fun `opening the app starts the server when it is stopped or its last start failed`() =
        runTest {
            for (status in listOf(ServerStatus.Stopped, ServerStatus.Error("boom"))) {
                serviceStatus.value = status
                viewModel.onScreenStarted(activity)
                advanceUntilIdle()
                viewModel.onScreenStopped(changingConfigurations = false)
            }

            assertStarts(2)
        }

    @Test
    fun `opening the app starts nothing with the setting off`() =
        runTest {
            configFlow.value = configFlow.value.copy(autoStartOnAppOpen = false)

            viewModel.onScreenStarted(activity)
            advanceUntilIdle()

            assertStarts(0)
        }

    @Test
    fun `opening the app starts nothing while the server runs, starts or stops`() =
        runTest {
            val running =
                ServerStatus.Running(
                    port = 8080,
                    bindingAddress = "127.0.0.1",
                    oauthEnabled = true,
                    publicUrlOverride = "",
                )
            for (status in listOf(running, ServerStatus.Starting, ServerStatus.Stopping)) {
                serviceStatus.value = status
                viewModel.onScreenStarted(activity)
                advanceUntilIdle()
                viewModel.onScreenStopped(changingConfigurations = false)
            }

            assertStarts(0)
        }

    @Test
    fun `opening the app starts nothing when Start is disabled, without accessibility or with blocked settings`() =
        runTest {
            every { PermissionUtils.isAccessibilityServiceEnabled(appContext, any()) } returns false
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()
            viewModel.onScreenStopped(changingConfigurations = false)

            every { PermissionUtils.isAccessibilityServiceEnabled(appContext, any()) } returns true
            val notOnDevice =
                SettingProblem(SettingProblem.Reason.BIND_ADDRESS_NOT_ON_DEVICE, "10.0.0.9 is not an address")
            every { listenerRules.check(any()) } returns ListenerSettingsCheck(specificAddressError = notOnDevice)
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()

            assertStarts(0)
        }

    @Test
    fun `a screen back from a configuration change starts nothing, the next opening does`() =
        runTest {
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()
            assertStarts(1)

            // Stopped by the user, then the phone rotates: the screen is recreated at once
            viewModel.onScreenStopped(changingConfigurations = true)
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()
            assertStarts(1)

            viewModel.onScreenStopped(changingConfigurations = false)
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()
            assertStarts(2)
        }

    @Test
    fun `going back to a main screen under another one starts nothing, after a stop in the top one`() =
        runTest {
            // Opened from the launcher, left, then opened again from a notification: a second screen on top
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()
            viewModel.onScreenStopped(changingConfigurations = false)
            serviceStatus.value =
                ServerStatus.Running(
                    port = 8080,
                    bindingAddress = "127.0.0.1",
                    oauthEnabled = true,
                    publicUrlOverride = "",
                )
            val top = newViewModel()
            top.onScreenStarted(activity)
            advanceUntilIdle()

            // Stop in the top screen, then Back: the screen under it starts before the top one stops
            serviceStatus.value = ServerStatus.Stopped
            viewModel.onScreenStarted(activity)
            top.onScreenStopped(changingConfigurations = false)
            advanceUntilIdle()

            assertStarts(1)
        }

    @Test
    fun `going back to the main screen from an approval screen starts nothing`() =
        runTest {
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()
            assertStarts(1)

            // An approval screen opens over the main one; the server stops meanwhile
            appScreens.onStarted()
            viewModel.onScreenStopped(changingConfigurations = false)
            serviceStatus.value = ServerStatus.Stopped

            // Done: back to the main screen, which starts before the approval screen stops
            viewModel.onScreenStarted(activity)
            appScreens.onStopped(changingConfigurations = false)
            advanceUntilIdle()

            assertStarts(1)
        }

    @Test
    fun `an app rotated before the settings are read still starts the server, once`() =
        runTest {
            viewModel.onScreenStarted(activity)
            viewModel.onScreenStopped(changingConfigurations = true)
            viewModel.onScreenStarted(activity)
            advanceUntilIdle()

            assertStarts(1)
        }

    @Test
    fun `a screen gone again before the settings are read starts nothing`() =
        runTest {
            viewModel.onScreenStarted(activity)
            viewModel.onScreenStopped(changingConfigurations = false)
            advanceUntilIdle()

            assertStarts(0)
        }
}
