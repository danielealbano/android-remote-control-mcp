package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.Context
import android.content.Intent
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.NotificationFilterMode
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.services.channel.EventChannelService
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("ChannelViewModel")
class ChannelViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val settingsRepository = mockk<SettingsRepository>(relaxed = true)
    private val appIconCache =
        mockk<com.danielealbano.androidremotecontrolmcp.services.apps.AppIconCache>(relaxed = true)
    private val appContext = mockk<Context>(relaxed = true)

    private val configFlow = MutableStateFlow(EventChannelConfig())

    private lateinit var viewModel: ChannelViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        every { settingsRepository.eventChannelConfig } returns configFlow
        coEvery { settingsRepository.getEventChannelConfig() } answers { configFlow.value }
        viewModel = ChannelViewModel(settingsRepository, appIconCache, appContext, testDispatcher)
    }

    @AfterEach
    fun teardown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `SMS events follow the refreshed group permission and SMS feature, and save the switch`() =
        runTest {
            mockkObject(SmsPermissions)
            try {
                every { SmsPermissions.isGranted(appContext) } returns true
                every { SmsPermissions.isMessagingSupported(appContext) } returns true
                viewModel.refreshPhonePermissions()
                assertEquals(true, viewModel.canReceiveSms.value)
                assertEquals(true, viewModel.isMessagingSupported.value)
                viewModel.updateSmsChannelEnabled(true)
                advanceUntilIdle()
                coVerify { settingsRepository.updateSmsChannelEnabled(true) }
                every { SmsPermissions.isGranted(appContext) } returns false
                viewModel.refreshPhonePermissions()
                assertEquals(false, viewModel.canReceiveSms.value)
                assertEquals(true, viewModel.isMessagingSupported.value)
                every { SmsPermissions.isMessagingSupported(appContext) } returns false
                viewModel.refreshPhonePermissions()
                assertEquals(false, viewModel.isMessagingSupported.value)
            } finally {
                unmockkObject(SmsPermissions)
            }
        }

    @Nested
    @DisplayName("initial state")
    inner class InitialState {
        @Test
        fun `initial config loaded from repository`() =
            runTest {
                advanceUntilIdle()
                assertEquals(EventChannelConfig(), viewModel.eventChannelConfig.value)
            }
    }

    @Nested
    @DisplayName("channel enabled")
    inner class ChannelEnabled {
        @Test
        fun `channelEnabled is null until the saved configuration is read, then the saved value`() =
            runTest {
                val saved = MutableSharedFlow<EventChannelConfig>()
                every { settingsRepository.eventChannelConfig } returns saved
                val pending = ChannelViewModel(settingsRepository, appIconCache, appContext, testDispatcher)
                backgroundScope.launch { pending.channelEnabled.collect {} }
                advanceUntilIdle()

                assertNull(pending.channelEnabled.value)

                saved.emit(EventChannelConfig(enabled = true))
                advanceUntilIdle()

                assertEquals(true, pending.channelEnabled.value)
            }

        @Test
        fun `updateChannelEnabled delegates to repository`() =
            runTest {
                advanceUntilIdle()
                viewModel.updateChannelEnabled(true)
                advanceUntilIdle()
                coVerify { settingsRepository.updateEventChannelEnabled(true) }
            }
    }

    @Nested
    @DisplayName("auth token")
    inner class AuthToken {
        @Test
        fun `updateAuthToken persists to repository`() =
            runTest {
                advanceUntilIdle()
                viewModel.updateAuthToken("my-new-token")
                advanceUntilIdle()
                coVerify { settingsRepository.updateEventChannelAuthToken("my-new-token") }
            }
    }

    @Nested
    @DisplayName("endpoint URL")
    inner class EndpointUrl {
        @Test
        fun `updateEndpointUrl validates and persists valid URL`() =
            runTest {
                every { settingsRepository.validateEndpointUrl("http://localhost:9090") } returns
                    Result.success("http://localhost:9090")

                viewModel.updateEndpointUrl("http://localhost:9090")
                advanceUntilIdle()

                assertNull(viewModel.endpointUrlError.value)
                coVerify { settingsRepository.updateEventChannelEndpointUrl("http://localhost:9090") }
            }

        @Test
        fun `updateEndpointUrl with empty string sets error`() =
            runTest {
                every { settingsRepository.validateEndpointUrl("") } returns
                    invalidSetting(SettingProblem.Reason.ENDPOINT_URL_EMPTY, "Endpoint URL cannot be empty")

                viewModel.updateEndpointUrl("")
                advanceUntilIdle()

                assertEquals(UiText(R.string.channel_endpoint_url_error_empty), viewModel.endpointUrlError.value)
            }
    }

    @Nested
    @DisplayName("notification filter")
    inner class NotificationFilter {
        @Test
        fun `toggleNotificationFilterApp adds to set`() =
            runTest {
                configFlow.value =
                    EventChannelConfig(
                        notifications =
                            com.danielealbano.androidremotecontrolmcp.data.model.NotificationChannelConfig(
                                filterApps = setOf("com.existing.app"),
                            ),
                    )

                viewModel.toggleNotificationFilterApp("com.new.app", true)
                advanceUntilIdle()

                coVerify {
                    settingsRepository.updateNotificationFilterApps(
                        setOf("com.existing.app", "com.new.app"),
                    )
                }
            }

        @Test
        fun `toggleNotificationFilterApp removes from set`() =
            runTest {
                configFlow.value =
                    EventChannelConfig(
                        notifications =
                            com.danielealbano.androidremotecontrolmcp.data.model.NotificationChannelConfig(
                                filterApps = setOf("com.existing.app", "com.remove.app"),
                            ),
                    )

                viewModel.toggleNotificationFilterApp("com.remove.app", false)
                advanceUntilIdle()

                coVerify {
                    settingsRepository.updateNotificationFilterApps(setOf("com.existing.app"))
                }
            }
    }

    @Nested
    @DisplayName("wifi settings")
    inner class WifiSettings {
        @Test
        fun `addWifiSsid adds to set`() =
            runTest {
                configFlow.value = EventChannelConfig()

                viewModel.addWifiSsid("MyNetwork")
                advanceUntilIdle()

                coVerify { settingsRepository.updateWifiSsids(setOf("MyNetwork")) }
            }

        @Test
        fun `removeWifiSsid removes from set`() =
            runTest {
                configFlow.value =
                    EventChannelConfig(
                        wifi =
                            com.danielealbano.androidremotecontrolmcp.data.model.WifiChannelConfig(
                                ssids = setOf("Network1", "Network2"),
                            ),
                    )

                viewModel.removeWifiSsid("Network1")
                advanceUntilIdle()

                coVerify { settingsRepository.updateWifiSsids(setOf("Network2")) }
            }
    }

    @Nested
    @DisplayName("calls settings")
    inner class CallsSettings {
        @Test
        fun `calls settings`() =
            runTest {
                advanceUntilIdle()
                viewModel.updateCallsChannelEnabled(true)
                viewModel.updateCallsNotifyOnRinging(false)
                viewModel.updateCallsNotifyOnStarted(false)
                viewModel.updateCallsNotifyOnEnded(false)
                viewModel.updateCallsNotifyOnMissed(false)
                advanceUntilIdle()
                coVerify { settingsRepository.updateCallsChannelEnabled(true) }
                coVerify { settingsRepository.updateCallsNotifyOnRinging(false) }
                coVerify { settingsRepository.updateCallsNotifyOnStarted(false) }
                coVerify { settingsRepository.updateCallsNotifyOnEnded(false) }
                coVerify { settingsRepository.updateCallsNotifyOnMissed(false) }

                mockkObject(CallsPermissions)
                try {
                    every { CallsPermissions.isCallsPermissionGranted(appContext) } returns true
                    every { CallsPermissions.isCallingSupported(appContext) } returns true
                    viewModel.refreshPhonePermissions()
                    assertEquals(true, viewModel.isCallsPermissionGranted.value)
                    assertEquals(true, viewModel.isCallingSupported.value)

                    every { CallsPermissions.isCallsPermissionGranted(appContext) } returns false
                    every { CallsPermissions.isCallingSupported(appContext) } returns false
                    viewModel.refreshPhonePermissions()
                    assertEquals(false, viewModel.isCallsPermissionGranted.value)
                    assertEquals(false, viewModel.isCallingSupported.value)
                } finally {
                    unmockkObject(CallsPermissions)
                }
            }
    }

    @Nested
    @DisplayName("installed apps")
    inner class InstalledApps {
        @Test
        fun `loadInstalledApps populates list from cache`() =
            runTest {
                val cachedApps =
                    listOf(
                        "com.a" to "Alpha",
                        "com.b" to "Bravo",
                    )
                every { appIconCache.getLaunchableApps() } returns cachedApps
                every { appIconCache.getAll() } returns emptyMap()

                viewModel.loadInstalledApps()
                advanceUntilIdle()

                assertEquals("Alpha", viewModel.installedApps.value[0].name)
                assertEquals("Bravo", viewModel.installedApps.value[1].name)
            }
    }

    @Nested
    @DisplayName("service intents")
    inner class ServiceIntents {
        @Test
        fun `start intent`() =
            runTest {
                mockkConstructor(Intent::class)
                try {
                    every { anyConstructed<Intent>().setAction(any()) } answers { self as Intent }
                    every {
                        anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>())
                    } answers { self as Intent }
                    viewModel.startChannel()
                    advanceUntilIdle()

                    verify { anyConstructed<Intent>().putExtra(EventChannelService.EXTRA_FROM_UI, true) }
                    verify { appContext.startForegroundService(any()) }
                } finally {
                    unmockkConstructor(Intent::class)
                }
            }
    }
}
