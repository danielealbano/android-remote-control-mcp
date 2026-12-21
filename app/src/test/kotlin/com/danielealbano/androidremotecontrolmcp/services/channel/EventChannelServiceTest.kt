// Note: EventChannelService extends android.app.Service. Full lifecycle tests (ACTION_START/STOP,
// listener creation, config observer) require Robolectric or instrumented tests. These JVM-only
// tests verify config validation logic, constants, contracts and the onStartCommand dispatch of a
// geofence intent on a plain instance whose collaborators are set directly.
package com.danielealbano.androidremotecontrolmcp.services.channel

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import com.danielealbano.androidremotecontrolmcp.data.model.CallsChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelConnectionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.NotificationChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.WifiChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsPlatform
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.SmsEventListener
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.WifiEventListener
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("EventChannelService")
class EventChannelServiceTest {
    @Nested
    @DisplayName("config validation")
    inner class ConfigValidation {
        @Test
        fun `empty endpoint url is blank`() {
            val config = EventChannelConfig(enabled = true, endpointUrl = "", authToken = "token")
            assertTrue(config.endpointUrl.isBlank())
        }

        @Test
        fun `empty auth token is blank`() {
            val config =
                EventChannelConfig(
                    enabled = true,
                    endpointUrl = "http://localhost:9090",
                    authToken = "",
                )
            assertTrue(config.authToken.isBlank())
        }

        @Test
        fun `config with blank endpoint is an unstartable shape regardless of token`() {
            // Live handleStart() gate (verified manually in Story 4) blocks on
            // endpointUrl.isBlank() alone; authToken is independent.
            val configBlankBoth =
                EventChannelConfig(enabled = true, endpointUrl = "", authToken = "")
            val configBlankEndpointWithToken =
                EventChannelConfig(enabled = true, endpointUrl = "", authToken = "x")
            assertTrue(configBlankBoth.endpointUrl.isBlank())
            assertTrue(configBlankEndpointWithToken.endpointUrl.isBlank())
        }

        @Test
        fun `config with non-blank endpoint and empty authToken is a startable shape`() {
            // Verifies the shape contract only — the live handleStart() gate is
            // covered by manual verification in Story 4 (Task 4.4).
            val config =
                EventChannelConfig(
                    enabled = true,
                    endpointUrl = "http://localhost:9090",
                    authToken = "",
                )
            assertFalse(config.endpointUrl.isBlank())
            assertTrue(config.authToken.isBlank())
        }

        @Test
        fun `whitespace-only endpoint is blank`() {
            val config = EventChannelConfig(enabled = true, endpointUrl = "   ", authToken = "token")
            assertTrue(config.endpointUrl.isBlank())
        }
    }

    @Nested
    @DisplayName("service status")
    inner class ServiceStatus {
        @Test
        fun `initial service status is Idle`() {
            assertEquals(ChannelConnectionStatus.Idle, EventChannelService.serviceStatus.value)
        }
    }

    @Nested
    @DisplayName("listener configuration logic")
    inner class ListenerConfigurationLogic {
        @Test
        fun `config with notifications enabled requires notification listener creation`() {
            val config =
                EventChannelConfig(
                    enabled = true,
                    endpointUrl = "http://localhost:9090",
                    authToken = "token",
                    notifications = NotificationChannelConfig(enabled = true),
                )
            assertTrue(config.notifications.enabled)
            assertFalse(config.wifi.enabled)
        }

        @Test
        fun `config with all listeners disabled means no active sources`() {
            val config =
                EventChannelConfig(
                    enabled = true,
                    endpointUrl = "http://localhost:9090",
                    authToken = "token",
                )
            assertFalse(config.notifications.enabled)
            assertFalse(config.wifi.enabled)
        }

        @Test
        fun `config with notifications and wifi enabled means two active sources`() {
            val config =
                EventChannelConfig(
                    enabled = true,
                    endpointUrl = "http://localhost:9090",
                    authToken = "token",
                    notifications = NotificationChannelConfig(enabled = true),
                    wifi = WifiChannelConfig(enabled = true),
                )
            assertTrue(config.notifications.enabled)
            assertTrue(config.wifi.enabled)
        }

        @Test
        fun `disabled channel config should stop service`() {
            val config = EventChannelConfig(enabled = false)
            assertFalse(config.enabled)
        }
    }

    @Nested
    @DisplayName("action constants")
    inner class ActionConstants {
        @Test
        fun `ACTION_START is correctly defined`() {
            assertEquals(
                "com.danielealbano.androidremotecontrolmcp.channel.START",
                EventChannelService.ACTION_START,
            )
        }

        @Test
        fun `ACTION_STOP is correctly defined`() {
            assertEquals(
                "com.danielealbano.androidremotecontrolmcp.channel.STOP",
                EventChannelService.ACTION_STOP,
            )
        }

        @Test
        fun `ACTION_GEOFENCE_EVENT is correctly defined`() {
            assertEquals(
                "com.danielealbano.androidremotecontrolmcp.channel.GEOFENCE_EVENT",
                EventChannelService.ACTION_GEOFENCE_EVENT,
            )
        }
    }

    @Nested
    @DisplayName("start command dispatch")
    inner class StartCommandDispatch {
        private fun languageService(): EventChannelService =
            EventChannelService().apply {
                settingsRepository = mockk<SettingsRepository>(relaxed = true)
                eventDispatcher = mockk<EventDispatcher>(relaxed = true)
                geofenceController = mockk<GeofenceChannelController>(relaxed = true)
                serverLogRepository = mockk<ServerLogRepository>(relaxed = true)
                privacyToolGate = mockk<PrivacyToolGate>(relaxed = true)
            }

        private fun configurationIn(languageTags: String): Configuration {
            val locales = mockk<LocaleList> { every { toLanguageTags() } returns languageTags }
            return mockk { every { getLocales() } returns locales }
        }

        private fun contextIn(languageTags: String): Context =
            mockk<Context>(relaxed = true) { every { resources.configuration } returns configurationIn(languageTags) }

        @Test
        fun `stopping the channel stops posting its notification again on a language change`() {
            val service = languageService()
            service.notificationLanguages.register(contextIn("it-IT"))
            assertTrue(service.notificationLanguages.isRegistered)

            service.onStartCommand(mockk<Intent> { every { action } returns EventChannelService.ACTION_STOP }, 0, 1)

            assertFalse(service.notificationLanguages.isRegistered)
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        @Test
        fun `a start follows the languages, and a start without an endpoint stops following them`() {
            val dispatcher = StandardTestDispatcher()
            Dispatchers.setMain(dispatcher)
            try {
                val service = spyk(languageService())
                // Started without an endpoint
                coEvery { service.settingsRepository.getEventChannelConfig() } returns
                    EventChannelConfig(enabled = true)
                val configuration = configurationIn("en-US")
                val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
                every { service.resources } returns resources
                every { service["buildForegroundNotification"]() } returns mockk<Notification>()
                val start =
                    mockk<Intent> {
                        every { action } returns EventChannelService.ACTION_START
                        every { getBooleanExtra(EventChannelService.EXTRA_FROM_UI, false) } returns true
                    }

                service.onStartCommand(start, 0, 1)
                assertTrue(service.notificationLanguages.isRegistered)

                dispatcher.scheduler.advanceUntilIdle()
                assertFalse(service.notificationLanguages.isRegistered)
            } finally {
                Dispatchers.resetMain()
            }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        @Test
        fun `overlapping starts read the channel configuration only once`() {
            val dispatcher = StandardTestDispatcher()
            Dispatchers.setMain(dispatcher)
            try {
                val service = spyk(languageService())
                // Started without an endpoint
                coEvery { service.settingsRepository.getEventChannelConfig() } returns
                    EventChannelConfig(enabled = true)
                val configuration = configurationIn("en-US")
                val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
                every { service.resources } returns resources
                every { service["buildForegroundNotification"]() } returns mockk<Notification>()
                val start =
                    mockk<Intent> {
                        every { action } returns EventChannelService.ACTION_START
                        every { getBooleanExtra(EventChannelService.EXTRA_FROM_UI, false) } returns true
                    }

                service.onStartCommand(start, 0, 1)
                service.onStartCommand(start, 0, 2)

                dispatcher.scheduler.advanceUntilIdle()
                coVerify(exactly = 1) { service.settingsRepository.getEventChannelConfig() }
            } finally {
                Dispatchers.resetMain()
            }
        }

        @Test
        fun `a language change while running posts the ongoing notification again`() {
            val notification = mockk<Notification>()
            mockkConstructor(Notification.Builder::class)
            try {
                every { anyConstructed<Notification.Builder>().setContentTitle(any()) } answers {
                    self as Notification.Builder
                }
                every { anyConstructed<Notification.Builder>().setSmallIcon(any<Int>()) } answers {
                    self as Notification.Builder
                }
                every { anyConstructed<Notification.Builder>().setOngoing(any()) } answers {
                    self as Notification.Builder
                }
                every { anyConstructed<Notification.Builder>().build() } returns notification
                val notificationManager = mockk<NotificationManager>(relaxed = true)
                val context = contextIn("en-US")
                every { context.getSystemService(NotificationManager::class.java) } returns notificationManager
                val service = languageService()
                service.notificationLanguages.register(context)

                service.notificationLanguages.onConfigurationChanged(configurationIn("it-IT"))

                verify(exactly = 1) { notificationManager.notify(any(), notification) }
            } finally {
                unmockkConstructor(Notification.Builder::class)
            }
        }

        @Test
        fun `the teardown stops following the languages`() {
            val service = languageService()
            service.notificationLanguages.register(contextIn("it-IT"))

            service.onDestroy()

            assertFalse(service.notificationLanguages.isRegistered)
        }

        @Test
        fun `onStartCommand forwards a geofence intent to the geofence controller`() {
            val geofenceController = mockk<GeofenceChannelController>(relaxed = true)
            val service =
                EventChannelService().apply {
                    settingsRepository = mockk<SettingsRepository>(relaxed = true)
                    eventDispatcher = mockk<EventDispatcher>(relaxed = true)
                    this.geofenceController = geofenceController
                    serverLogRepository = mockk<ServerLogRepository>(relaxed = true)
                    privacyToolGate = mockk<PrivacyToolGate>(relaxed = true)
                }
            val intent = mockk<Intent> { every { action } returns EventChannelService.ACTION_GEOFENCE_EVENT }

            val result = service.onStartCommand(intent, 0, 1)

            verify { geofenceController.handleGeofenceIntent(intent) }
            assertEquals(Service.START_STICKY, result)
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        @Test
        fun `ACTION_REFRESH_SOURCES starts the calls listener only once the listeners started`() {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            mockkObject(CallsPermissions)
            try {
                every { CallsPermissions.isCallsPermissionGranted(any()) } returns true
                every { CallsPermissions.isCallingSupported(any()) } returns true
                val settings = mockk<SettingsRepository>(relaxed = true)
                coEvery { settings.getEventChannelConfig() } returns
                    EventChannelConfig(enabled = true, calls = CallsChannelConfig(enabled = true))
                val platform = mockk<CallsPlatform>(relaxed = true)
                val service =
                    EventChannelService().apply {
                        settingsRepository = settings
                        eventDispatcher = mockk<EventDispatcher>(relaxed = true)
                        geofenceController = mockk<GeofenceChannelController>(relaxed = true)
                        serverLogRepository = mockk<ServerLogRepository>(relaxed = true)
                        privacyToolGate = mockk<PrivacyToolGate>(relaxed = true)
                        callsPlatform = platform
                        callsManager = mockk<CallsManager>(relaxed = true)
                        callPartyResolver = mockk<CallPartyResolver>(relaxed = true)
                        // The mockable android.jar grants every permission: the location type stays
                        foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    }
                val intent = mockk<Intent> { every { action } returns EventChannelService.ACTION_REFRESH_SOURCES }

                service.onStartCommand(intent, 0, 1)
                coVerify(exactly = 0) { settings.getEventChannelConfig() }
                verify(exactly = 0) { platform.registerCallStateListener(any()) }

                service.listenersStarted = true
                service.onStartCommand(intent, 0, 2)
                verify(exactly = 1) { platform.registerCallStateListener(any()) }

                service.onDestroy()
                assertFalse(service.listenersStarted)
            } finally {
                unmockkObject(CallsPermissions)
                Dispatchers.resetMain()
            }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        @Test
        fun `ACTION_REFRESH_SOURCES starts and stops the SMS listener with its switch and the SMS permission`() {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            mockkObject(CallsPermissions, SmsPermissions)
            mockkConstructor(SmsEventListener::class)
            try {
                every { CallsPermissions.isCallsPermissionGranted(any()) } returns false
                every { CallsPermissions.isCallingSupported(any()) } returns false
                every { anyConstructed<SmsEventListener>().start() } just Runs
                every { anyConstructed<SmsEventListener>().stop() } just Runs
                val service =
                    languageService().apply {
                        callPartyResolver = mockk<CallPartyResolver>(relaxed = true)
                        // The mockable android.jar grants every permission: the location type stays
                        foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                        listenersStarted = true
                    }
                val intent = mockk<Intent> { every { action } returns EventChannelService.ACTION_REFRESH_SOURCES }

                fun refresh(
                    enabled: Boolean,
                    permitted: Boolean,
                ) {
                    coEvery { service.settingsRepository.getEventChannelConfig() } returns
                        EventChannelConfig(enabled = true, smsEnabled = enabled)
                    every { SmsPermissions.isGranted(any()) } returns permitted
                    service.onStartCommand(intent, 0, 1)
                }

                fun verifyCalls(
                    starts: Int,
                    stops: Int,
                ) {
                    verify(exactly = starts) { anyConstructed<SmsEventListener>().start() }
                    verify(exactly = stops) { anyConstructed<SmsEventListener>().stop() }
                }

                refresh(enabled = true, permitted = false)
                refresh(enabled = false, permitted = true)
                verifyCalls(starts = 0, stops = 0)

                refresh(enabled = true, permitted = true)
                refresh(enabled = true, permitted = true)
                verifyCalls(starts = 1, stops = 0)

                refresh(enabled = false, permitted = true)
                verifyCalls(starts = 1, stops = 1)

                refresh(enabled = true, permitted = true)
                refresh(enabled = true, permitted = false)
                verifyCalls(starts = 2, stops = 2)

                refresh(enabled = true, permitted = true)
                service.onStartCommand(mockk { every { action } returns EventChannelService.ACTION_STOP }, 0, 2)
                verifyCalls(starts = 3, stops = 3)

                service.listenersStarted = true
                refresh(enabled = true, permitted = true)
                service.onDestroy()
                verifyCalls(starts = 4, stops = 4)
            } finally {
                unmockkConstructor(SmsEventListener::class)
                unmockkObject(CallsPermissions, SmsPermissions)
                Dispatchers.resetMain()
            }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        @Test
        fun `ACTION_REFRESH_SOURCES has the WiFi listener report its networks again, once the listeners started`() {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            mockkObject(CallsPermissions)
            try {
                every { CallsPermissions.isCallsPermissionGranted(any()) } returns true
                every { CallsPermissions.isCallingSupported(any()) } returns true
                val wifi = WifiChannelConfig(enabled = true, ssids = setOf("Home"))
                val settings = mockk<SettingsRepository>(relaxed = true)
                coEvery { settings.getEventChannelConfig() } returns EventChannelConfig(enabled = true, wifi = wifi)
                val listener = mockk<WifiEventListener>(relaxed = true)
                val service =
                    EventChannelService().apply {
                        settingsRepository = settings
                        eventDispatcher = mockk<EventDispatcher>(relaxed = true)
                        geofenceController = mockk<GeofenceChannelController>(relaxed = true)
                        serverLogRepository = mockk<ServerLogRepository>(relaxed = true)
                        privacyToolGate = mockk<PrivacyToolGate>(relaxed = true)
                        callsPlatform = mockk<CallsPlatform>(relaxed = true)
                        callsManager = mockk<CallsManager>(relaxed = true)
                        callPartyResolver = mockk<CallPartyResolver>(relaxed = true)
                        wifiEventListener = listener
                        // The mockable android.jar grants every permission: the location type stays
                        foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    }
                val intent = mockk<Intent> { every { action } returns EventChannelService.ACTION_REFRESH_SOURCES }

                service.onStartCommand(intent, 0, 1)
                verify(exactly = 0) { listener.refreshConnectionState() }

                service.listenersStarted = true
                service.onStartCommand(intent, 0, 2)
                verifyOrder {
                    listener.updateConfig(wifi)
                    listener.refreshConnectionState()
                }
                verify(exactly = 1) { listener.refreshConnectionState() }

                service.onDestroy()
            } finally {
                unmockkObject(CallsPermissions)
                Dispatchers.resetMain()
            }
        }
    }

    @Nested
    @DisplayName("foreground service type")
    inner class ForegroundServiceType {
        @Test
        fun `foreground service type`() {
            val location = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            val specialUse = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            // Special use without fine location
            assertEquals(specialUse, channelServiceType(fineLocation = false, backgroundLocation = true, fromUi = true))
            // Location from the UI, with or without background location
            assertEquals(location, channelServiceType(fineLocation = true, backgroundLocation = false, fromUi = true))
            assertEquals(location, channelServiceType(fineLocation = true, backgroundLocation = true, fromUi = true))
            // At boot, location only with background location
            assertEquals(
                specialUse,
                channelServiceType(fineLocation = true, backgroundLocation = false, fromUi = false),
            )
            assertEquals(location, channelServiceType(fineLocation = true, backgroundLocation = true, fromUi = false))
        }
    }
}
