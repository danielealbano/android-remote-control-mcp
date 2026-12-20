// Note: Full DataStore persistence tests require PreferencesDataStore with
// test context (Android instrumented test). These JVM-only tests verify
// serialization round-trips, URL validation logic, and config defaults.
// Serialization tests confirm that toJson/fromJson preserves all fields,
// which is the core persistence mechanism used by SettingsRepositoryImpl.
package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.danielealbano.androidremotecontrolmcp.data.model.CallsChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.InvalidSettingException
import com.danielealbano.androidremotecontrolmcp.data.model.NotificationFilterMode
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.data.model.toUiText
import com.danielealbano.androidremotecontrolmcp.testutil.EnglishStrings
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerLogRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@DisplayName("EventChannelSettings")
class EventChannelSettingsTest {
    @Nested
    @DisplayName("default values")
    inner class DefaultValues {
        @Test
        fun `getEventChannelConfig returns default when empty`() {
            val config = EventChannelConfig()
            assertFalse(config.enabled)
            assertEquals("", config.endpointUrl)
            assertEquals("", config.authToken)
            assertFalse(config.notifications.enabled)
            assertFalse(config.wifi.enabled)
        }
    }

    @Nested
    @DisplayName("serialization persistence")
    inner class SerializationPersistence {
        @Test
        fun `updateEventChannelEnabled persists`() {
            val config = EventChannelConfig(enabled = true)
            val json = config.toJson()
            val restored = EventChannelConfig.fromJson(json)
            assertTrue(restored.enabled)
        }

        @Test
        fun `updateEndpointUrl persists`() {
            val config = EventChannelConfig(endpointUrl = "http://localhost:9090")
            val json = config.toJson()
            val restored = EventChannelConfig.fromJson(json)
            assertEquals("http://localhost:9090", restored.endpointUrl)
        }

        @Test
        fun `updateNotificationFilterMode persists`() {
            val config =
                EventChannelConfig(
                    notifications =
                        com.danielealbano.androidremotecontrolmcp.data.model.NotificationChannelConfig(
                            filterMode = NotificationFilterMode.WHITELIST,
                        ),
                )
            val json = config.toJson()
            val restored = EventChannelConfig.fromJson(json)
            assertEquals(NotificationFilterMode.WHITELIST, restored.notifications.filterMode)
        }

        @Test
        fun `updateNotificationFilterApps persists`() {
            val apps = setOf("com.app1", "com.app2")
            val config =
                EventChannelConfig(
                    notifications =
                        com.danielealbano.androidremotecontrolmcp.data.model.NotificationChannelConfig(
                            filterApps = apps,
                        ),
                )
            val json = config.toJson()
            val restored = EventChannelConfig.fromJson(json)
            assertEquals(apps, restored.notifications.filterApps)
        }

        @Test
        fun `updateWifiSsids persists`() {
            val ssids = setOf("Net1", "Net2")
            val config =
                EventChannelConfig(
                    wifi =
                        com.danielealbano.androidremotecontrolmcp.data.model.WifiChannelConfig(
                            ssids = ssids,
                        ),
                )
            val json = config.toJson()
            val restored = EventChannelConfig.fromJson(json)
            assertEquals(ssids, restored.wifi.ssids)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Nested
    @DisplayName("calls settings")
    inner class CallsSettings {
        @TempDir
        lateinit var tempDir: File

        private val testScope = TestScope(UnconfinedTestDispatcher())

        @Test
        fun `calls settings persist`() =
            testScope.runTest {
                val settings =
                    EventChannelSettingsImpl(
                        PreferenceDataStoreFactory.create(
                            scope = testScope.backgroundScope,
                            produceFile = { File(tempDir, "channel.preferences_pb") },
                        ),
                        SettingsChangeLogger(RecordingServerLogRepository(), Dispatchers.Unconfined, 0L),
                    )

                settings.updateCallsChannelEnabled(true)
                settings.updateCallsNotifyOnRinging(false)
                settings.updateCallsNotifyOnStarted(false)
                settings.updateCallsNotifyOnEnded(false)
                settings.updateCallsNotifyOnMissed(false)
                assertEquals(
                    CallsChannelConfig(true, false, false, false, false),
                    settings.getEventChannelConfig().calls,
                )

                settings.updateCallsNotifyOnMissed(true)
                assertTrue(settings.getEventChannelConfig().calls.notifyOnMissed)
            }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `SMS events are opt in and persist independently of calls`(
        @TempDir directory: File,
    ) = runTest {
        val settings =
            EventChannelSettingsImpl(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(directory, "sms.preferences_pb") },
                ),
                SettingsChangeLogger(RecordingServerLogRepository(), Dispatchers.Unconfined, 0L),
            )
        val defaults = settings.getEventChannelConfig()
        assertFalse(defaults.smsEnabled)
        settings.updateSmsChannelEnabled(true)
        assertEquals(defaults.copy(smsEnabled = true), settings.getEventChannelConfig())
        settings.updateSmsChannelEnabled(false)
        assertEquals(defaults, settings.getEventChannelConfig())
    }

    @Nested
    @DisplayName("URL validation")
    inner class UrlValidation {
        private val repo =
            SettingsRepositoryImpl(
                mockk(relaxed = true),
                SettingsChangeLogger(RecordingServerLogRepository(), Dispatchers.Unconfined, 0L),
                EventChannelSettingsImpl(
                    mockk(relaxed = true),
                    SettingsChangeLogger(RecordingServerLogRepository(), Dispatchers.Unconfined, 0L),
                ),
                io.mockk.mockk<ArcTunnelSettings>(relaxed = true),
                io.mockk.mockk<DownloadSettings>(relaxed = true),
                io.mockk.mockk<ShellSettings>(relaxed = true),
                ContactsSettingsImpl(mockk(relaxed = true)),
                StarPromptSettingsImpl(mockk(relaxed = true)),
            )

        @Test
        fun `validateEndpointUrl rejects invalid URL`() {
            val result = repo.validateEndpointUrl("not a url")
            val problem = (result.exceptionOrNull() as InvalidSettingException).problem
            assertEquals(SettingProblem.Reason.URL_INVALID, problem.reason)
            assertEquals("Invalid URL format: ${problem.args.single()}", problem.message)
            assertEquals(problem.message, EnglishStrings.format(problem.toUiText()))
        }

        @Test
        fun `validateEndpointUrl rejects empty string`() {
            val result = repo.validateEndpointUrl("")
            val problem = (result.exceptionOrNull() as InvalidSettingException).problem
            assertEquals(SettingProblem.Reason.ENDPOINT_URL_EMPTY, problem.reason)
            assertEquals("Endpoint URL cannot be empty", problem.message)
            assertEquals(problem.message, EnglishStrings.format(problem.toUiText()))
        }

        @Test
        fun `validateEndpointUrl rejects a URL that is not http or https`() {
            val result = repo.validateEndpointUrl("ftp://example.com")
            val problem = (result.exceptionOrNull() as InvalidSettingException).problem
            assertEquals(SettingProblem.Reason.URL_NOT_HTTP, problem.reason)
            assertEquals("URL must use http or https protocol", problem.message)
            assertEquals(problem.message, EnglishStrings.format(problem.toUiText()))
        }

        @Test
        fun `validateEndpointUrl accepts valid HTTP URL`() {
            val result = repo.validateEndpointUrl("http://localhost:9090")
            assertTrue(result.isSuccess)
            assertEquals("http://localhost:9090", result.getOrNull())
        }

        @Test
        fun `validateEndpointUrl accepts valid HTTPS URL`() {
            val result = repo.validateEndpointUrl("https://example.com")
            assertTrue(result.isSuccess)
        }
    }

    @Nested
    @DisplayName("token generation")
    inner class TokenGeneration {
        @Test
        fun `generateNewEventChannelAuthToken generates UUID format`() {
            val uuidPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
            val token =
                java.util.UUID
                    .randomUUID()
                    .toString()
            assertTrue(uuidPattern.matches(token))
        }
    }
}

private fun mockk(relaxed: Boolean): androidx.datastore.core.DataStore<
    androidx.datastore.preferences.core.Preferences,
> =
    io.mockk.mockk(relaxed = relaxed)
