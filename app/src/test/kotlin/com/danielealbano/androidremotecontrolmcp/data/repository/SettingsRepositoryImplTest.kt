package com.danielealbano.androidremotecontrolmcp.data.repository

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.test
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinPermissions
import com.danielealbano.androidremotecontrolmcp.data.model.CertificateSource
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.InvalidSettingException
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.RedactionMode
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.data.model.ShellLimit
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.toUiText
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.testutil.EnglishStrings
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerLogRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("SettingsRepositoryImpl")
class SettingsRepositoryImplTest {
    @TempDir
    lateinit var tempDir: File

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: SettingsRepositoryImpl
    private lateinit var serverLogRepository: RecordingServerLogRepository

    private var testFileCounter = 0

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0

        testFileCounter++
        dataStore =
            PreferenceDataStoreFactory.create(
                scope = testScope.backgroundScope,
                produceFile = { File(tempDir, "test_settings_$testFileCounter.preferences_pb") },
            )
        serverLogRepository = RecordingServerLogRepository()
        val changeLogger =
            SettingsChangeLogger(
                serverLogRepository,
                testDispatcher,
                SettingsChangeLogger.COALESCE_WINDOW_MS,
            )
        repository =
            SettingsRepositoryImpl(
                dataStore,
                changeLogger,
                EventChannelSettingsImpl(dataStore, changeLogger),
                ArcTunnelSettingsImpl(dataStore, changeLogger),
                DownloadSettingsImpl(dataStore, changeLogger),
                ShellSettingsImpl(dataStore, changeLogger, mockk(relaxed = true)),
                ContactsSettingsImpl(dataStore),
                StarPromptSettingsImpl(dataStore),
            )
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    @Nested
    @DisplayName("getServerConfig")
    inner class GetServerConfig {
        @Test
        fun `returns default values when no settings stored`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                assertEquals(ServerConfig.DEFAULT_PORT, config.port)
                assertEquals(BindingAddress.LOCALHOST, config.bindingAddress)
                assertFalse(config.autoStartOnBoot)
                assertFalse(config.hideFromRecents)
                assertTrue(config.toolCallIndicatorEnabled)
                assertFalse(config.httpsEnabled)
                assertEquals(CertificateSource.AUTO_GENERATED, config.certificateSource)
                assertEquals(ServerConfig.DEFAULT_CERTIFICATE_HOSTNAME, config.certificateHostname)
                assertFalse(config.tunnelEnabled)
                assertEquals(TunnelProviderType.ARC_TUNNEL, config.tunnelProvider)
                assertEquals("", config.ngrokAuthtoken)
                assertEquals("", config.ngrokDomain)
                assertEquals("", config.deviceSlug)
                assertTrue(config.arcTunnelStatusCheckEnabled)
            }

        @Test
        fun `getServerConfig generates token on first call when none stored`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                assertTrue(config.bearerToken.isNotEmpty())
                val initialized = dataStore.data.first()[booleanPreferencesKey("bearer_token_initialized")]
                assertEquals(true, initialized)
            }

        @Test
        fun `getServerConfig preserves existing token on upgrade path`() =
            testScope.runTest {
                // Simulate an upgrade: a non-empty token was persisted by a previous
                // app version that did not yet write the BEARER_TOKEN_INITIALIZED flag.
                dataStore.edit { prefs ->
                    prefs[stringPreferencesKey("bearer_token")] = "legacy-token"
                }

                val config = repository.getServerConfig()

                assertEquals("legacy-token", config.bearerToken)
                val initialized = dataStore.data.first()[booleanPreferencesKey("bearer_token_initialized")]
                assertEquals(true, initialized)
            }

        @Test
        fun `getServerConfig returns empty token after explicit clear`() =
            testScope.runTest {
                // First call generates the token and sets the initialized flag.
                val generated = repository.getServerConfig()
                assertTrue(generated.bearerToken.isNotEmpty())

                // Explicit clear via updateBearerToken("").
                repository.updateBearerToken("")

                // Second call must return the empty token AS-IS — no regeneration.
                val cleared = repository.getServerConfig()
                assertEquals("", cleared.bearerToken)

                // The initialized flag remains true.
                val initialized = dataStore.data.first()[booleanPreferencesKey("bearer_token_initialized")]
                assertEquals(true, initialized)
            }

        @Test
        fun `auto-generated bearer token is UUID format`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                val uuidPattern =
                    Regex(
                        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
                    )
                assertTrue(uuidPattern.matches(config.bearerToken))
            }

        @Test
        fun `auto-generated bearer token is persisted`() =
            testScope.runTest {
                val firstRead = repository.getServerConfig()
                val secondRead = repository.getServerConfig()

                assertEquals(firstRead.bearerToken, secondRead.bearerToken)
            }

        @Test
        fun `serverConfig exposes the shell config`() =
            testScope.runTest {
                repository.updateShellAutoAllowElevation(true)
                repository.updateShellLimit(ShellLimit.OUTPUT_PER_CALL_KIB, 8).getOrThrow()

                val shellConfig = repository.getServerConfig().shellConfig

                assertTrue(shellConfig.autoAllowElevation)
                assertEquals(8, shellConfig.limit(ShellLimit.OUTPUT_PER_CALL_KIB))
            }
    }

    @Nested
    @DisplayName("updatePort")
    inner class UpdatePort {
        @Test
        fun `updates port value`() =
            testScope.runTest {
                repository.updatePort(9090)
                val config = repository.getServerConfig()

                assertEquals(9090, config.port)
            }
    }

    @Nested
    @DisplayName("updateBindingAddress")
    inner class UpdateBindingAddress {
        @Test
        fun `updates binding address to NETWORK`() =
            testScope.runTest {
                repository.updateBindingAddress(BindingAddress.NETWORK)
                val config = repository.getServerConfig()

                assertEquals(BindingAddress.NETWORK, config.bindingAddress)
            }

        @Test
        fun `updates binding address back to LOCALHOST`() =
            testScope.runTest {
                repository.updateBindingAddress(BindingAddress.NETWORK)
                repository.updateBindingAddress(BindingAddress.LOCALHOST)
                val config = repository.getServerConfig()

                assertEquals(BindingAddress.LOCALHOST, config.bindingAddress)
            }

        @Test
        fun `SPECIFIC binds to the specific address, saved as typed`() =
            testScope.runTest {
                repository.updateSpecificBindAddress(" 192.168.1.20")
                repository.updateBindingAddress(BindingAddress.SPECIFIC)
                val config = repository.getServerConfig()

                assertEquals(BindingAddress.SPECIFIC, config.bindingAddress)
                assertEquals(" 192.168.1.20", config.specificBindAddress)
                assertEquals("192.168.1.20", config.bindHost)
            }
    }

    @Nested
    @DisplayName("tunnel local port")
    inner class TunnelLocalPort {
        private val tunnelLocalPortKey = intPreferencesKey("tunnel_local_port")

        @Test
        fun `a fresh install gets a random port of the dynamic range, chosen once`() =
            testScope.runTest {
                val port = repository.getServerConfig().tunnelLocalPort

                assertTrue(
                    port in ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MIN..ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MAX,
                    "port $port",
                )
                repository.ensureAuthModelMigrated()
                assertEquals(port, repository.getServerConfig().tunnelLocalPort)
                assertEquals(port, dataStore.data.first()[tunnelLocalPortKey])
            }

        @Test
        fun `an existing install keeps forwarding to the server port`() =
            testScope.runTest {
                dataStore.edit { it[booleanPreferencesKey("bearer_token_initialized")] = true }

                assertEquals(ServerConfig.DEFAULT_PORT, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `an existing install with its own server port forwards to it`() =
            testScope.runTest {
                dataStore.edit { it[intPreferencesKey("port")] = 9090 }

                assertEquals(9090, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `an install with tunnel settings counts as existing`() =
            testScope.runTest {
                dataStore.edit { it[stringPreferencesKey("cloudflare_tunnel_token")] = "token" }

                assertEquals(ServerConfig.DEFAULT_PORT, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `an existing install whose HTTPS kept its Cloudflare or ngrok tunnel off gets a random port`() =
            testScope.runTest {
                val cases =
                    listOf(
                        TunnelProviderType.CLOUDFLARE to null,
                        TunnelProviderType.NGROK to BindingAddress.NETWORK,
                    )
                for ((provider, binding) in cases) {
                    dataStore.edit {
                        it.clear()
                        it[booleanPreferencesKey("bearer_token_initialized")] = true
                        it[booleanPreferencesKey("https_enabled")] = true
                        it[booleanPreferencesKey("tunnel_enabled")] = true
                        it[stringPreferencesKey("tunnel_provider")] = provider.name
                        binding?.let { address -> it[stringPreferencesKey("binding_address")] = address.name }
                    }

                    val port = repository.getServerConfig().tunnelLocalPort

                    assertTrue(
                        port in ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MIN..ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MAX,
                        "$provider: port $port",
                    )
                }
            }

        @Test
        fun `an existing install keeps the server port when HTTPS did not keep a Cloudflare or ngrok tunnel off`() =
            testScope.runTest {
                val cases =
                    listOf(
                        // HTTPS off, tunnel disabled, the free E2E tunnel: the tunnel ran, or none runs on the port
                        mapOf("https_enabled" to false, "tunnel_enabled" to true) to TunnelProviderType.CLOUDFLARE,
                        mapOf("https_enabled" to true, "tunnel_enabled" to false) to TunnelProviderType.NGROK,
                        mapOf("https_enabled" to true, "tunnel_enabled" to true) to TunnelProviderType.ARC_TUNNEL,
                    )
                for ((flags, provider) in cases) {
                    dataStore.edit {
                        it.clear()
                        it[booleanPreferencesKey("bearer_token_initialized")] = true
                        flags.forEach { (key, value) -> it[booleanPreferencesKey(key)] = value }
                        it[stringPreferencesKey("tunnel_provider")] = provider.name
                    }

                    val port = repository.getServerConfig().tunnelLocalPort

                    assertEquals(ServerConfig.DEFAULT_PORT, port, "$flags $provider")
                }
            }

        @Test
        fun `an install from before the provider choice counts with its migrated provider, Cloudflare`() =
            testScope.runTest {
                // No tunnel_provider saved yet: it becomes Cloudflare, before the tunnel port is chosen
                dataStore.edit {
                    it[booleanPreferencesKey("bearer_token_initialized")] = true
                    it[booleanPreferencesKey("https_enabled")] = true
                    it[booleanPreferencesKey("tunnel_enabled")] = true
                }

                val config = repository.getServerConfig()

                assertEquals(TunnelProviderType.CLOUDFLARE, config.tunnelProvider)
                assertTrue(
                    config.tunnelLocalPort in
                        ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MIN..ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MAX,
                    "port ${config.tunnelLocalPort}",
                )
            }

        @Test
        fun `a specific IP binding never counts as one HTTPS kept a tunnel off on`() =
            testScope.runTest {
                dataStore.edit {
                    it[booleanPreferencesKey("bearer_token_initialized")] = true
                    it[booleanPreferencesKey("https_enabled")] = true
                    it[booleanPreferencesKey("tunnel_enabled")] = true
                    it[stringPreferencesKey("tunnel_provider")] = TunnelProviderType.CLOUDFLARE.name
                    it[stringPreferencesKey("binding_address")] = BindingAddress.SPECIFIC.name
                }

                assertEquals(ServerConfig.DEFAULT_PORT, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `an install with a saved tunnel provider counts as existing`() =
            testScope.runTest {
                dataStore.edit { it[stringPreferencesKey("tunnel_provider")] = TunnelProviderType.NGROK.name }

                assertEquals(ServerConfig.DEFAULT_PORT, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `a saved tunnel local port is kept`() =
            testScope.runTest {
                dataStore.edit { it[tunnelLocalPortKey] = 50000 }

                assertEquals(50000, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `updates the tunnel local port`() =
            testScope.runTest {
                repository.updateTunnelLocalPort(49200)

                assertEquals(49200, repository.getServerConfig().tunnelLocalPort)
            }

        @Test
        fun `until it is chosen the flow shows the server port`() =
            testScope.runTest {
                dataStore.edit { it[intPreferencesKey("port")] = 9090 }

                assertEquals(9090, repository.serverConfig.first().tunnelLocalPort)
            }
    }

    @Nested
    @DisplayName("updateBearerToken")
    inner class UpdateBearerToken {
        @Test
        fun `updates bearer token`() =
            testScope.runTest {
                repository.updateBearerToken("custom-token-123")
                val config = repository.getServerConfig()

                assertEquals("custom-token-123", config.bearerToken)
            }
    }

    @Nested
    @DisplayName("generateNewBearerToken")
    inner class GenerateNewBearerToken {
        @Test
        fun `generates new UUID token`() =
            testScope.runTest {
                val token = repository.generateNewBearerToken()

                val uuidPattern =
                    Regex(
                        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
                    )
                assertTrue(uuidPattern.matches(token))
            }

        @Test
        fun `persists the generated token`() =
            testScope.runTest {
                val token = repository.generateNewBearerToken()
                val config = repository.getServerConfig()

                assertEquals(token, config.bearerToken)
            }

        @Test
        fun `generates different token each time`() =
            testScope.runTest {
                val token1 = repository.generateNewBearerToken()
                val token2 = repository.generateNewBearerToken()

                assertNotEquals(token1, token2)
            }
    }

    @Nested
    @DisplayName("updateAutoStartOnBoot")
    inner class UpdateAutoStartOnBoot {
        @Test
        fun `enables auto start on boot`() =
            testScope.runTest {
                repository.updateAutoStartOnBoot(true)
                val config = repository.getServerConfig()

                assertTrue(config.autoStartOnBoot)
            }

        @Test
        fun `disables auto start on boot`() =
            testScope.runTest {
                repository.updateAutoStartOnBoot(true)
                repository.updateAutoStartOnBoot(false)
                val config = repository.getServerConfig()

                assertFalse(config.autoStartOnBoot)
            }
    }

    @Nested
    @DisplayName("updateHideFromRecents")
    inner class UpdateHideFromRecents {
        @Test
        fun `enables hide from recents`() =
            testScope.runTest {
                repository.updateHideFromRecents(true)
                val config = repository.getServerConfig()

                assertTrue(config.hideFromRecents)
            }

        @Test
        fun `disables hide from recents`() =
            testScope.runTest {
                repository.updateHideFromRecents(true)
                repository.updateHideFromRecents(false)
                val config = repository.getServerConfig()

                assertFalse(config.hideFromRecents)
            }
    }

    @Nested
    @DisplayName("updateBlockLocalNetworkDownloads")
    inner class UpdateBlockLocalNetworkDownloads {
        @Test
        fun `is off by default`() =
            testScope.runTest {
                assertFalse(repository.getServerConfig().blockLocalNetworkDownloads)
            }

        @Test
        fun `enables the block`() =
            testScope.runTest {
                repository.updateBlockLocalNetworkDownloads(true)

                assertTrue(repository.getServerConfig().blockLocalNetworkDownloads)
            }

        @Test
        fun `disables the block`() =
            testScope.runTest {
                repository.updateBlockLocalNetworkDownloads(true)
                repository.updateBlockLocalNetworkDownloads(false)

                assertFalse(repository.getServerConfig().blockLocalNetworkDownloads)
            }
    }

    @Nested
    @DisplayName("updateToolCallIndicatorEnabled")
    inner class UpdateToolCallIndicatorEnabled {
        @Test
        fun `disables tool call indicator`() =
            testScope.runTest {
                repository.updateToolCallIndicatorEnabled(false)

                assertFalse(repository.getServerConfig().toolCallIndicatorEnabled)
            }

        @Test
        fun `enables tool call indicator`() =
            testScope.runTest {
                repository.updateToolCallIndicatorEnabled(false)
                repository.updateToolCallIndicatorEnabled(true)

                assertTrue(repository.getServerConfig().toolCallIndicatorEnabled)
            }
    }

    @Nested
    @DisplayName("auto-stop after inactivity")
    inner class AutoStopAfterInactivity {
        @Test
        fun `is off by default and keeps any number of minutes`() =
            testScope.runTest {
                assertEquals(0, repository.getServerConfig().autoStopAfterInactivityMinutes)

                for (minutes in listOf(30, 1, 5000, 0)) {
                    repository.updateAutoStopAfterInactivityMinutes(minutes)
                    assertEquals(minutes, repository.getServerConfig().autoStopAfterInactivityMinutes)
                }
            }

        @Test
        fun `a change is logged once, with both times as the user reads them`() =
            testScope.runTest {
                repository.updateAutoStopAfterInactivityMinutes(45)
                repository.updateAutoStopAfterInactivityMinutes(60)

                advanceTimeBy(SettingsChangeLogger.COALESCE_WINDOW_MS)
                runCurrent()

                val log = serverLogRepository.ofType(ServerLogEntry.Type.SETTINGS).single()
                assertEquals("Auto-stop after inactivity changed: Off → 1 hour", log.message)
            }

        @Test
        fun `a negative number is refused and changes nothing`() =
            testScope.runTest {
                repository.updateAutoStopAfterInactivityMinutes(30)

                assertTrue(repository.validateAutoStopAfterInactivityMinutes(-1).isFailure)
                assertTrue(runCatching { repository.updateAutoStopAfterInactivityMinutes(-1) }.isFailure)

                assertEquals(30, repository.getServerConfig().autoStopAfterInactivityMinutes)
            }
    }

    @Nested
    @DisplayName("tool-call indicator wait")
    inner class ToolCallIndicatorWait {
        @Test
        fun `defaults to fifteen seconds and persists both boundaries`() =
            testScope.runTest {
                assertEquals(15, repository.getServerConfig().toolCallIndicatorWaitSeconds)

                repository.updateToolCallIndicatorWaitSeconds(0)
                assertEquals(0, repository.getServerConfig().toolCallIndicatorWaitSeconds)

                repository.updateToolCallIndicatorWaitSeconds(60)
                assertEquals(60, repository.getServerConfig().toolCallIndicatorWaitSeconds)
            }

        @Test
        fun `coalesces wait changes into one settings log entry with old and new seconds`() =
            testScope.runTest {
                repository.updateToolCallIndicatorWaitSeconds(30)
                repository.updateToolCallIndicatorWaitSeconds(17)

                advanceTimeBy(SettingsChangeLogger.COALESCE_WINDOW_MS)
                runCurrent()

                val log = serverLogRepository.ofType(ServerLogEntry.Type.SETTINGS).single()
                assertEquals("Banner wait changed: 15 → 17 s", log.message)
                assertEquals(17, repository.getServerConfig().toolCallIndicatorWaitSeconds)
            }

        @Test
        fun `invalid waits have a typed range problem and do not change storage`() =
            testScope.runTest {
                for (seconds in listOf(-1, 61)) {
                    val problem = repository.validateToolCallIndicatorWaitSeconds(seconds).exceptionOrNull()
                    assertEquals(
                        SettingProblem.Reason.TOOL_CALL_INDICATOR_WAIT_OUT_OF_RANGE,
                        (problem as InvalidSettingException).problem.reason,
                    )
                    assertEquals(listOf(0, 60), problem.problem.args)
                    val update = runCatching { repository.updateToolCallIndicatorWaitSeconds(seconds) }
                    assertTrue(update.exceptionOrNull() is InvalidSettingException)
                }
                assertEquals(15, repository.getServerConfig().toolCallIndicatorWaitSeconds)
                advanceTimeBy(SettingsChangeLogger.COALESCE_WINDOW_MS)
                runCurrent()
                assertTrue(serverLogRepository.ofType(ServerLogEntry.Type.SETTINGS).isEmpty())
            }
    }

    @Nested
    @DisplayName("updateHttpsEnabled")
    inner class UpdateHttpsEnabled {
        @Test
        fun `enables HTTPS`() =
            testScope.runTest {
                repository.updateHttpsEnabled(true)
                val config = repository.getServerConfig()

                assertTrue(config.httpsEnabled)
            }

        @Test
        fun `disables HTTPS`() =
            testScope.runTest {
                repository.updateHttpsEnabled(true)
                repository.updateHttpsEnabled(false)
                val config = repository.getServerConfig()

                assertFalse(config.httpsEnabled)
            }
    }

    @Nested
    @DisplayName("updateCertificateSource")
    inner class UpdateCertificateSource {
        @Test
        fun `updates certificate source to CUSTOM`() =
            testScope.runTest {
                repository.updateCertificateSource(CertificateSource.CUSTOM)
                val config = repository.getServerConfig()

                assertEquals(CertificateSource.CUSTOM, config.certificateSource)
            }
    }

    @Nested
    @DisplayName("updateCertificateHostname")
    inner class UpdateCertificateHostname {
        @Test
        fun `updates certificate hostname`() =
            testScope.runTest {
                repository.updateCertificateHostname("my-device.local")
                val config = repository.getServerConfig()

                assertEquals("my-device.local", config.certificateHostname)
            }
    }

    @Nested
    @DisplayName("validatePort")
    inner class ValidatePort {
        @Test
        fun `valid port returns success`() {
            assertTrue(repository.validatePort(8080).isSuccess)
        }

        @Test
        fun `port 1 is valid`() {
            assertTrue(repository.validatePort(1).isSuccess)
        }

        @Test
        fun `port 65535 is valid`() {
            assertTrue(repository.validatePort(65535).isSuccess)
        }

        @Test
        fun `port 0 is invalid`() {
            assertTrue(repository.validatePort(0).isFailure)
        }

        @Test
        fun `port 65536 is invalid`() {
            assertTrue(repository.validatePort(65536).isFailure)
        }

        @Test
        fun `negative port is invalid`() {
            assertTrue(repository.validatePort(-1).isFailure)
        }
    }

    @Nested
    @DisplayName("validateCertificateHostname")
    inner class ValidateCertificateHostname {
        @Test
        fun `valid hostname returns success`() {
            assertTrue(repository.validateCertificateHostname("android-mcp.local").isSuccess)
        }

        @Test
        fun `single label hostname is valid`() {
            assertTrue(repository.validateCertificateHostname("localhost").isSuccess)
        }

        @Test
        fun `empty hostname is invalid`() {
            assertTrue(repository.validateCertificateHostname("").isFailure)
        }

        @Test
        fun `blank hostname is invalid`() {
            assertTrue(repository.validateCertificateHostname("   ").isFailure)
        }

        @Test
        fun `hostname with spaces is invalid`() {
            assertTrue(repository.validateCertificateHostname("my host").isFailure)
        }

        @Test
        fun `hostname with underscore is invalid`() {
            assertTrue(repository.validateCertificateHostname("my_host.local").isFailure)
        }
    }

    @Nested
    @DisplayName("validation problems")
    inner class ValidationProblems {
        private fun problemOf(result: Result<*>): SettingProblem {
            val failure = result.exceptionOrNull() as InvalidSettingException
            return failure.problem
        }

        @Test
        fun `each refused value carries its reason, the values its translated text shows and the English message`() {
            val expected =
                listOf(
                    repository.validatePort(0) to
                        SettingProblem(
                            SettingProblem.Reason.PORT_OUT_OF_RANGE,
                            "Port must be between 1 and 65535",
                            listOf(1, 65535),
                        ),
                    repository.validateCertificateHostname(" ") to
                        SettingProblem(
                            SettingProblem.Reason.CERTIFICATE_HOSTNAME_EMPTY,
                            "Certificate hostname must not be empty",
                        ),
                    repository.validateCertificateHostname("my host") to
                        SettingProblem(
                            SettingProblem.Reason.CERTIFICATE_HOSTNAME_INVALID,
                            "Certificate hostname contains invalid characters. " +
                                "Use only letters, digits, hyphens, and dots.",
                        ),
                    repository.validateFileSizeLimit(0) to
                        SettingProblem(
                            SettingProblem.Reason.FILE_SIZE_LIMIT_OUT_OF_RANGE,
                            "File size limit must be at least ${ServerConfig.MIN_FILE_SIZE_LIMIT_MB} MB",
                            listOf(ServerConfig.MIN_FILE_SIZE_LIMIT_MB),
                        ),
                    repository.validateDownloadTimeout(0) to
                        SettingProblem(
                            SettingProblem.Reason.DOWNLOAD_TIMEOUT_OUT_OF_RANGE,
                            "Download timeout must be at least ${ServerConfig.MIN_DOWNLOAD_TIMEOUT_SECONDS} seconds",
                            listOf(ServerConfig.MIN_DOWNLOAD_TIMEOUT_SECONDS),
                        ),
                    repository.validateDeviceSlug("a".repeat(ServerConfig.MAX_DEVICE_SLUG_LENGTH + 1)) to
                        SettingProblem(
                            SettingProblem.Reason.DEVICE_SLUG_TOO_LONG,
                            "Device slug must be at most ${ServerConfig.MAX_DEVICE_SLUG_LENGTH} characters",
                            listOf(ServerConfig.MAX_DEVICE_SLUG_LENGTH),
                        ),
                    repository.validateDeviceSlug("work-phone") to
                        SettingProblem(
                            SettingProblem.Reason.DEVICE_SLUG_INVALID,
                            "Device slug can only contain letters, digits, and underscores",
                        ),
                    repository.validatePublicUrlOverride("ftp://host.example") to
                        SettingProblem(SettingProblem.Reason.URL_NOT_HTTP, "URL must use http or https protocol"),
                )
            expected.forEach { (result, problem) ->
                assertEquals(problem, problemOf(result))
                // The screens show the same English as adb and the server
                assertEquals(problem.message, EnglishStrings.format(problem.toUiText()), problem.reason.name)
            }
        }

        @Test
        fun `an address that does not parse names the parser's reason`() {
            val problem = problemOf(repository.validatePublicUrlOverride("not a url"))

            assertEquals(SettingProblem.Reason.URL_INVALID, problem.reason)
            assertEquals("Invalid URL format: ${problem.args.single()}", problem.message)
            assertEquals(problem.message, EnglishStrings.format(problem.toUiText()))
        }
    }

    @Nested
    @DisplayName("serverConfig Flow")
    inner class ServerConfigFlow {
        @Test
        fun `emits default config initially`() =
            testScope.runTest {
                repository.serverConfig.test {
                    val config = awaitItem()
                    assertEquals(ServerConfig.DEFAULT_PORT, config.port)
                    assertEquals(BindingAddress.LOCALHOST, config.bindingAddress)
                    cancelAndIgnoreRemainingEvents()
                }
            }

        @Test
        fun `emits updated config after port change`() =
            testScope.runTest {
                repository.serverConfig.test {
                    awaitItem() // initial emission

                    repository.updatePort(9090)
                    val updated = awaitItem()
                    assertEquals(9090, updated.port)

                    cancelAndIgnoreRemainingEvents()
                }
            }

        @Test
        fun `emits updated config after binding address change`() =
            testScope.runTest {
                repository.serverConfig.test {
                    awaitItem() // initial emission

                    repository.updateBindingAddress(BindingAddress.NETWORK)
                    val updated = awaitItem()
                    assertEquals(BindingAddress.NETWORK, updated.bindingAddress)

                    cancelAndIgnoreRemainingEvents()
                }
            }

        @Test
        fun `Flow does not auto-generate bearer token when empty`() =
            testScope.runTest {
                // The Flow should NOT have side effects — it simply maps preferences.
                // Auto-generation only happens via getServerConfig().
                repository.serverConfig.test {
                    val config = awaitItem()
                    assertTrue(config.bearerToken.isEmpty())

                    cancelAndIgnoreRemainingEvents()
                }
            }

        @Test
        fun `Flow reflects token after getServerConfig auto-generates it`() =
            testScope.runTest {
                // getServerConfig() triggers auto-generation and persists it
                val generated = repository.getServerConfig()
                assertTrue(generated.bearerToken.isNotEmpty())

                // Flow should now emit the persisted token
                repository.serverConfig.test {
                    val config = awaitItem()
                    assertEquals(generated.bearerToken, config.bearerToken)

                    cancelAndIgnoreRemainingEvents()
                }
            }
    }

    @Nested
    @DisplayName("updateTunnelEnabled")
    inner class UpdateTunnelEnabled {
        @Test
        fun `enables tunnel`() =
            testScope.runTest {
                repository.updateTunnelEnabled(true)
                val config = repository.getServerConfig()

                assertTrue(config.tunnelEnabled)
            }

        @Test
        fun `disables tunnel`() =
            testScope.runTest {
                repository.updateTunnelEnabled(true)
                repository.updateTunnelEnabled(false)
                val config = repository.getServerConfig()

                assertFalse(config.tunnelEnabled)
            }

        @Test
        fun `turning a tunnel on brings back a dismissed Register with card`() =
            testScope.runTest {
                repository.updateRegisterCardDismissed(true)

                repository.updateTunnelEnabled(true)

                assertFalse(repository.registerCardDismissed.first())
            }

        @Test
        fun `a tunnel already on, or turned off, leaves the Register with card dismissed`() =
            testScope.runTest {
                repository.updateTunnelEnabled(true)
                repository.updateRegisterCardDismissed(true)

                repository.updateTunnelEnabled(true)
                assertTrue(repository.registerCardDismissed.first())
                repository.updateTunnelEnabled(false)
                assertTrue(repository.registerCardDismissed.first())
            }
    }

    @Nested
    @DisplayName("Register with card")
    inner class RegisterCard {
        @Test
        fun `dismissal persists and defaults to false`() =
            testScope.runTest {
                assertFalse(repository.registerCardDismissed.first())
                repository.updateRegisterCardDismissed(true)
                assertTrue(repository.registerCardDismissed.first())
            }
    }

    @Nested
    @DisplayName("tunnel-provider migration")
    inner class TunnelProviderMigration {
        @Test
        fun `migration keeps Cloudflare for an install that touched tunnel settings`() =
            testScope.runTest {
                dataStore.edit { it[booleanPreferencesKey("tunnel_enabled")] = true }

                repository.ensureAuthModelMigrated()

                assertEquals(TunnelProviderType.CLOUDFLARE, repository.serverConfig.first().tunnelProvider)
            }

        @Test
        fun `migration keeps an explicitly stored provider`() =
            testScope.runTest {
                dataStore.edit {
                    it[stringPreferencesKey("tunnel_provider")] = TunnelProviderType.NGROK.name
                    it[booleanPreferencesKey("tunnel_enabled")] = true
                }

                repository.ensureAuthModelMigrated()

                assertEquals(TunnelProviderType.NGROK, repository.serverConfig.first().tunnelProvider)
            }

        @Test
        fun `migration leaves a fresh install on the new default`() =
            testScope.runTest {
                repository.ensureAuthModelMigrated()

                assertEquals(TunnelProviderType.ARC_TUNNEL, repository.serverConfig.first().tunnelProvider)
                assertEquals(null, dataStore.data.first()[stringPreferencesKey("tunnel_provider")])
            }

        @Test
        fun `migration runs once`() =
            testScope.runTest {
                dataStore.edit {
                    it[booleanPreferencesKey("tunnel_provider_migrated")] = true
                    it[booleanPreferencesKey("tunnel_enabled")] = true
                }

                repository.ensureAuthModelMigrated()
                repository.ensureAuthModelMigrated()

                assertEquals(TunnelProviderType.ARC_TUNNEL, repository.serverConfig.first().tunnelProvider)
            }

        @Test
        fun `serverConfig maps the arc tunnel keys`() =
            testScope.runTest {
                dataStore.edit {
                    it[stringPreferencesKey("arc_tunnel_base_address")] = "tunnel.example.org"
                    it[booleanPreferencesKey("arc_tunnel_ct_check_enabled")] = false
                    it[booleanPreferencesKey("arc_tunnel_status_check_enabled")] = false
                    it[stringPreferencesKey("arc_tunnel_edge_override")] = "10.0.0.1:18443"
                    it[stringPreferencesKey("arc_tunnel_trusted_ca_pem")] = "pem"
                }

                val config = repository.serverConfig.first()

                assertEquals("tunnel.example.org", config.arcTunnelBaseAddress)
                assertFalse(config.arcTunnelCtCheckEnabled)
                assertFalse(config.arcTunnelStatusCheckEnabled)
                assertEquals("10.0.0.1:18443", config.arcTunnelEdgeOverride)
                assertEquals("pem", config.arcTunnelTrustedCaPem)
            }
    }

    @Nested
    @DisplayName("updateTunnelProvider")
    inner class UpdateTunnelProvider {
        @Test
        fun `updates tunnel provider to NGROK`() =
            testScope.runTest {
                repository.updateTunnelProvider(TunnelProviderType.NGROK)
                val config = repository.getServerConfig()

                assertEquals(TunnelProviderType.NGROK, config.tunnelProvider)
            }

        @Test
        fun `updates tunnel provider to CLOUDFLARE`() =
            testScope.runTest {
                repository.updateTunnelProvider(TunnelProviderType.NGROK)
                repository.updateTunnelProvider(TunnelProviderType.CLOUDFLARE)
                val config = repository.getServerConfig()

                assertEquals(TunnelProviderType.CLOUDFLARE, config.tunnelProvider)
            }
    }

    @Nested
    @DisplayName("updateNgrokAuthtoken")
    inner class UpdateNgrokAuthtoken {
        @Test
        fun `updates ngrok authtoken`() =
            testScope.runTest {
                repository.updateNgrokAuthtoken("test-authtoken-abc123")
                val config = repository.getServerConfig()

                assertEquals("test-authtoken-abc123", config.ngrokAuthtoken)
            }

        @Test
        fun `reads persisted ngrok authtoken`() =
            testScope.runTest {
                repository.updateNgrokAuthtoken("persisted-token")
                val config1 = repository.getServerConfig()
                val config2 = repository.getServerConfig()

                assertEquals(config1.ngrokAuthtoken, config2.ngrokAuthtoken)
            }
    }

    @Nested
    @DisplayName("updateNgrokDomain")
    inner class UpdateNgrokDomain {
        @Test
        fun `updates ngrok domain`() =
            testScope.runTest {
                repository.updateNgrokDomain("my-app.ngrok-free.app")
                val config = repository.getServerConfig()

                assertEquals("my-app.ngrok-free.app", config.ngrokDomain)
            }

        @Test
        fun `reads persisted ngrok domain`() =
            testScope.runTest {
                repository.updateNgrokDomain("test-domain.ngrok.io")
                val config1 = repository.getServerConfig()
                val config2 = repository.getServerConfig()

                assertEquals(config1.ngrokDomain, config2.ngrokDomain)
            }
    }

    @Nested
    @DisplayName("updateCloudflareTunnelMode")
    inner class UpdateCloudflareTunnelMode {
        @Test
        fun `defaults to FREE when unset`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                assertEquals(CloudflareTunnelMode.FREE, config.cloudflareTunnelMode)
            }

        @Test
        fun `persists TOKEN mode`() =
            testScope.runTest {
                repository.updateCloudflareTunnelMode(CloudflareTunnelMode.TOKEN)
                val config = repository.getServerConfig()

                assertEquals(CloudflareTunnelMode.TOKEN, config.cloudflareTunnelMode)
            }

        @Test
        fun `unknown stored mode falls back to FREE`() =
            testScope.runTest {
                dataStore.edit { prefs ->
                    prefs[stringPreferencesKey("cloudflare_tunnel_mode")] = "NOT_A_MODE"
                }
                val config = repository.getServerConfig()

                assertEquals(CloudflareTunnelMode.FREE, config.cloudflareTunnelMode)
            }
    }

    @Nested
    @DisplayName("updateCloudflareTunnelToken")
    inner class UpdateCloudflareTunnelToken {
        @Test
        fun `defaults to empty when unset`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                assertEquals("", config.cloudflareTunnelToken)
            }

        @Test
        fun `persists token`() =
            testScope.runTest {
                repository.updateCloudflareTunnelToken("cf-token-xyz789")
                val config = repository.getServerConfig()

                assertEquals("cf-token-xyz789", config.cloudflareTunnelToken)
            }
    }

    @Nested
    @DisplayName("updateCloudflareTunnelExtraArgs")
    inner class UpdateCloudflareTunnelExtraArgs {
        @Test
        fun `defaults to empty when unset`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                assertEquals("", config.cloudflareTunnelExtraArgs)
            }

        @Test
        fun `persists extra args`() =
            testScope.runTest {
                repository.updateCloudflareTunnelExtraArgs("--edge region1.v2.argotunnel.com:7844")
                val config = repository.getServerConfig()

                assertEquals("--edge region1.v2.argotunnel.com:7844", config.cloudflareTunnelExtraArgs)
            }
    }

    @Nested
    @DisplayName("updateCloudflareTunnelRunArgs")
    inner class UpdateCloudflareTunnelRunArgs {
        @Test
        fun `defaults to empty when unset`() =
            testScope.runTest {
                val config = repository.getServerConfig()

                assertEquals("", config.cloudflareTunnelRunArgs)
            }

        @Test
        fun `persists run args`() =
            testScope.runTest {
                repository.updateCloudflareTunnelRunArgs("--post-quantum")
                val config = repository.getServerConfig()

                assertEquals("--post-quantum", config.cloudflareTunnelRunArgs)
            }
    }

    @Nested
    @DisplayName("updateDeviceSlug")
    inner class UpdateDeviceSlug {
        @Test
        fun `persists device slug`() =
            testScope.runTest {
                repository.updateDeviceSlug("pixel7")
                val config = repository.getServerConfig()
                assertEquals("pixel7", config.deviceSlug)
            }

        @Test
        fun `persists empty device slug`() =
            testScope.runTest {
                repository.updateDeviceSlug("test_device")
                repository.updateDeviceSlug("")
                val config = repository.getServerConfig()
                assertEquals("", config.deviceSlug)
            }

        @Test
        fun `emits updated config via flow`() =
            testScope.runTest {
                repository.serverConfig.test {
                    val initial = awaitItem()
                    assertEquals("", initial.deviceSlug)

                    repository.updateDeviceSlug("my_phone")
                    val updated = awaitItem()
                    assertEquals("my_phone", updated.deviceSlug)

                    cancelAndIgnoreRemainingEvents()
                }
            }
    }

    @Nested
    @DisplayName("validateDeviceSlug")
    inner class ValidateDeviceSlug {
        @Test
        fun `accepts empty slug`() {
            assertTrue(repository.validateDeviceSlug("").isSuccess)
        }

        @Test
        fun `accepts valid slug with letters and digits`() {
            assertTrue(repository.validateDeviceSlug("pixel7").isSuccess)
        }

        @Test
        fun `accepts valid slug with underscores`() {
            assertTrue(repository.validateDeviceSlug("work_phone_1").isSuccess)
        }

        @Test
        fun `accepts valid slug with uppercase letters`() {
            assertTrue(repository.validateDeviceSlug("MyPhone").isSuccess)
        }

        @Test
        fun `accepts slug with only underscores`() {
            assertTrue(repository.validateDeviceSlug("___").isSuccess)
        }

        @Test
        fun `accepts slug at max length`() {
            val slug = "a".repeat(ServerConfig.MAX_DEVICE_SLUG_LENGTH)
            assertTrue(repository.validateDeviceSlug(slug).isSuccess)
        }

        @Test
        fun `rejects slug exceeding max length`() {
            val slug = "a".repeat(ServerConfig.MAX_DEVICE_SLUG_LENGTH + 1)
            val result = repository.validateDeviceSlug(slug)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("at most") == true)
        }

        @Test
        fun `rejects slug with hyphens`() {
            val result = repository.validateDeviceSlug("work-phone")
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("letters, digits, and underscores") == true)
        }

        @Test
        fun `rejects slug with spaces`() {
            val result = repository.validateDeviceSlug("my phone")
            assertTrue(result.isFailure)
        }

        @Test
        fun `rejects slug with special characters`() {
            val result = repository.validateDeviceSlug("phone@1")
            assertTrue(result.isFailure)
        }
    }

    @Nested
    @DisplayName("Storage Location Methods")
    inner class StorageLocationMethods {
        private val locationsKey = stringPreferencesKey("authorized_storage_locations")

        @Nested
        @DisplayName("getStoredLocations")
        inner class GetStoredLocations {
            @Test
            fun `returns empty list when no data stored`() =
                testScope.runTest {
                    val result = repository.getStoredLocations()

                    assertTrue(result.isEmpty())
                }

            @Test
            fun `returns stored locations`() =
                testScope.runTest {
                    val json =
                        "[{\"id\":\"loc1\",\"name\":\"Downloads\"," +
                            "\"path\":\"/Downloads\",\"description\":\"My downloads\"," +
                            "\"treeUri\":\"content://com.android.externalstorage.documents" +
                            "/tree/primary%3ADownloads\"}]"
                    dataStore.edit { prefs -> prefs[locationsKey] = json }

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertEquals("Downloads", result[0].name)
                    assertEquals("/Downloads", result[0].path)
                    assertEquals("My downloads", result[0].description)
                    assertEquals(
                        "content://com.android.externalstorage.documents/tree/primary%3ADownloads",
                        result[0].treeUri,
                    )
                    assertTrue(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            fun `handles corrupt JSON gracefully and returns empty list`() =
                testScope.runTest {
                    dataStore.edit { prefs -> prefs[locationsKey] = "not-valid-json{{{" }

                    val result = repository.getStoredLocations()

                    assertTrue(result.isEmpty())
                }
        }

        @Nested
        @DisplayName("addStoredLocation")
        inner class AddStoredLocation {
            @Test
            fun `appends to existing list`() =
                testScope.runTest {
                    val existing =
                        "[{\"id\":\"loc1\",\"name\":\"Downloads\"," +
                            "\"path\":\"/\",\"description\":\"\"," +
                            "\"treeUri\":\"content://test/tree/1\"}]"
                    dataStore.edit { prefs -> prefs[locationsKey] = existing }

                    val newLocation =
                        SettingsRepository.StoredLocation(
                            id = "loc2",
                            name = "Documents",
                            path = "/Documents",
                            description = "Work docs",
                            treeUri = "content://test/tree/2",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(newLocation)

                    val result = repository.getStoredLocations()
                    assertEquals(2, result.size)
                    assertEquals("loc1", result[0].id)
                    assertTrue(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                    assertEquals("loc2", result[1].id)
                    assertEquals("Documents", result[1].name)
                    assertEquals("/Documents", result[1].path)
                    assertEquals("Work docs", result[1].description)
                    assertEquals("content://test/tree/2", result[1].treeUri)
                    assertTrue(result[1].allowWrite)
                    assertTrue(result[1].allowDelete)
                }

            @Test
            fun `works on empty list`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/Downloads",
                            description = "First location",
                            treeUri = "content://test/tree/1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertEquals("Downloads", result[0].name)
                    assertEquals("First location", result[0].description)
                    assertTrue(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }
        }

        @Nested
        @DisplayName("removeStoredLocation")
        inner class RemoveStoredLocation {
            @Test
            fun `removes matching entry`() =
                testScope.runTest {
                    val loc1 =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    val loc2 =
                        SettingsRepository.StoredLocation(
                            id = "loc2",
                            name = "Documents",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/2",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(loc1)
                    repository.addStoredLocation(loc2)

                    repository.removeStoredLocation("loc1")

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("loc2", result[0].id)
                }

            @Test
            fun `is no-op for non-existent ID`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    repository.removeStoredLocation("non-existent-id")

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                }
        }

        @Nested
        @DisplayName("updateLocationDescription")
        inner class UpdateLocationDescription {
            @Test
            fun `updates matching entry`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "Old description",
                            treeUri = "content://test/tree/1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationDescription("loc1", "New description")

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("New description", result[0].description)
                    assertEquals("loc1", result[0].id)
                    assertEquals("Downloads", result[0].name)
                    assertEquals("content://test/tree/1", result[0].treeUri)
                }

            @Test
            fun `is no-op for non-existent ID`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "Original",
                            treeUri = "content://test/tree/1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationDescription("non-existent-id", "New description")

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("Original", result[0].description)
                }
        }

        @Nested
        @DisplayName("Migration")
        inner class Migration {
            @Test
            fun `getStoredLocations migrates old JSON object format to new array format`() =
                testScope.runTest {
                    val oldFormatJson =
                        "{\"com.android.externalstorage.documents/tree/primary\":" +
                            "\"content://com.android.externalstorage.documents" +
                            "/tree/primary%3A\"}"
                    dataStore.edit { prefs -> prefs[locationsKey] = oldFormatJson }

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals(
                        "com.android.externalstorage.documents/tree/primary",
                        result[0].id,
                    )
                    assertEquals(
                        "content://com.android.externalstorage.documents/tree/primary%3A",
                        result[0].treeUri,
                    )
                    assertTrue(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            fun `getStoredLocations preserves data during migration`() =
                testScope.runTest {
                    val oldFormatJson =
                        "{\"com.test/primary\":" +
                            "\"content://com.test/tree/primary%3A\"," +
                            "\"com.test/secondary\":" +
                            "\"content://com.test/tree/secondary%3A\"}"
                    dataStore.edit { prefs -> prefs[locationsKey] = oldFormatJson }

                    val result = repository.getStoredLocations()

                    assertEquals(2, result.size)

                    val loc1 = result.find { it.id == "com.test/primary" }
                    val loc2 = result.find { it.id == "com.test/secondary" }

                    assertTrue(loc1 != null)
                    assertEquals("content://com.test/tree/primary%3A", loc1!!.treeUri)
                    assertEquals("primary", loc1.name)
                    assertEquals("/", loc1.path)
                    assertEquals("", loc1.description)
                    assertTrue(loc1.allowWrite)
                    assertTrue(loc1.allowDelete)

                    assertTrue(loc2 != null)
                    assertEquals("content://com.test/tree/secondary%3A", loc2!!.treeUri)
                    assertEquals("secondary", loc2.name)
                    assertEquals("/", loc2.path)
                    assertEquals("", loc2.description)
                    assertTrue(loc2.allowWrite)
                    assertTrue(loc2.allowDelete)
                }

            @Test
            fun `getStoredLocations returns empty list for completely invalid JSON`() =
                testScope.runTest {
                    dataStore.edit { prefs -> prefs[locationsKey] = "<<<completely-invalid>>>" }

                    val result = repository.getStoredLocations()

                    assertTrue(result.isEmpty())
                }

            @Test
            @Suppress("MaxLineLength")
            fun `migration from stored location without permission fields defaults to allowWrite=true and allowDelete=true`() =
                testScope.runTest {
                    val json =
                        "[{\"id\":\"loc1\",\"name\":\"Downloads\"," +
                            "\"path\":\"/Downloads\",\"description\":\"My downloads\"," +
                            "\"treeUri\":\"content://com.android.externalstorage.documents" +
                            "/tree/primary%3ADownloads\"}]"
                    dataStore.edit { prefs -> prefs[locationsKey] = json }

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertTrue(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            @Suppress("MaxLineLength")
            fun `migration from stored location with null permission fields defaults to allowWrite=true and allowDelete=true`() =
                testScope.runTest {
                    val json =
                        "[{\"id\":\"loc1\",\"name\":\"Downloads\"," +
                            "\"path\":\"/Downloads\",\"description\":\"My downloads\"," +
                            "\"treeUri\":\"content://com.android.externalstorage.documents" +
                            "/tree/primary%3ADownloads\",\"allowWrite\":null,\"allowDelete\":null}]"
                    dataStore.edit { prefs -> prefs[locationsKey] = json }

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertTrue(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            @Suppress("MaxLineLength")
            fun `migration from stored location with corrupted permission fields defaults to allowWrite=false and allowDelete=false`() =
                testScope.runTest {
                    val json =
                        "[{\"id\":\"loc1\",\"name\":\"Downloads\"," +
                            "\"path\":\"/Downloads\",\"description\":\"My downloads\"," +
                            "\"treeUri\":\"content://com.android.externalstorage.documents" +
                            "/tree/primary%3ADownloads\"," +
                            "\"allowWrite\":\"invalid\",\"allowDelete\":123}]"
                    dataStore.edit { prefs -> prefs[locationsKey] = json }

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertFalse(result[0].allowWrite)
                    assertFalse(result[0].allowDelete)
                }
        }

        @Nested
        @DisplayName("Permission Serialization")
        inner class PermissionSerialization {
            @Test
            fun `stored location with permissions serializes and deserializes correctly`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/Downloads",
                            description = "Test location",
                            treeUri = "content://test/tree/1",
                            allowWrite = false,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertFalse(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            fun `permission flag round-trip true to false to true`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Test",
                            path = "/test",
                            description = "Test location",
                            treeUri = "content://test/tree/loc1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowWrite("loc1", false)
                    var result = repository.getStoredLocations()
                    assertFalse(result[0].allowWrite)

                    repository.updateLocationAllowWrite("loc1", true)
                    result = repository.getStoredLocations()
                    assertTrue(result[0].allowWrite)
                }

            @Test
            fun `stored location with both permissions false serializes correctly`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/Downloads",
                            description = "Test location",
                            treeUri = "content://test/tree/1",
                            allowWrite = false,
                            allowDelete = false,
                        )
                    repository.addStoredLocation(location)

                    val result = repository.getStoredLocations()

                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertFalse(result[0].allowWrite)
                    assertFalse(result[0].allowDelete)
                }
        }

        @Nested
        @DisplayName("updateLocationAllowWrite")
        inner class UpdateLocationAllowWrite {
            @Test
            fun `updateLocationAllowWrite updates the flag`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/1",
                            allowWrite = false,
                            allowDelete = false,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowWrite("loc1", true)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertTrue(result[0].allowWrite)
                    assertFalse(result[0].allowDelete)
                }

            @Test
            fun `updateLocationAllowWrite updates flag from true to false`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Test",
                            path = "/test",
                            description = "Test location",
                            treeUri = "content://test/tree/loc1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowWrite("loc1", false)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertFalse(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            fun `updateLocationAllowWrite for non-existent location does nothing`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/1",
                            allowWrite = false,
                            allowDelete = false,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowWrite("non-existent", true)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertFalse(result[0].allowWrite)
                    assertFalse(result[0].allowDelete)
                }
        }

        @Nested
        @DisplayName("updateLocationAllowDelete")
        inner class UpdateLocationAllowDelete {
            @Test
            fun `updateLocationAllowDelete updates the flag`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/1",
                            allowWrite = false,
                            allowDelete = false,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowDelete("loc1", true)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertFalse(result[0].allowWrite)
                    assertTrue(result[0].allowDelete)
                }

            @Test
            fun `updateLocationAllowDelete updates flag from true to false`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Test",
                            path = "/test",
                            description = "Test location",
                            treeUri = "content://test/tree/loc1",
                            allowWrite = true,
                            allowDelete = true,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowDelete("loc1", false)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertTrue(result[0].allowWrite)
                    assertFalse(result[0].allowDelete)
                }

            @Test
            fun `updateLocationAllowDelete for non-existent location does nothing`() =
                testScope.runTest {
                    val location =
                        SettingsRepository.StoredLocation(
                            id = "loc1",
                            name = "Downloads",
                            path = "/",
                            description = "",
                            treeUri = "content://test/tree/1",
                            allowWrite = false,
                            allowDelete = false,
                        )
                    repository.addStoredLocation(location)

                    repository.updateLocationAllowDelete("non-existent", true)

                    val result = repository.getStoredLocations()
                    assertEquals(1, result.size)
                    assertEquals("loc1", result[0].id)
                    assertFalse(result[0].allowWrite)
                    assertFalse(result[0].allowDelete)
                }
        }
    }

    @Nested
    @DisplayName("tool permissions")
    inner class ToolPermissions {
        @Test
        fun `updateToolPermissionsConfig with disabled tools persists`() =
            runTest {
                val config = ToolPermissionsConfig(disabledTools = setOf("tap", "swipe"))
                repository.updateToolPermissionsConfig(config)

                val result = repository.getServerConfig()
                assertEquals(setOf("tap", "swipe"), result.toolPermissionsConfig.disabledTools)
            }

        @Test
        fun `updateToolPermissionsConfig with disabled params persists`() =
            runTest {
                val config =
                    ToolPermissionsConfig(
                        disabledParams = mapOf("get_screen_state" to setOf("include_screenshot")),
                    )
                repository.updateToolPermissionsConfig(config)

                val result = repository.getServerConfig()
                assertEquals(
                    mapOf("get_screen_state" to setOf("include_screenshot")),
                    result.toolPermissionsConfig.disabledParams,
                )
            }

        @Test
        fun `empty config round-trip`() =
            runTest {
                repository.updateToolPermissionsConfig(ToolPermissionsConfig())

                val result = repository.getServerConfig()
                assertEquals(ToolPermissionsConfig(), result.toolPermissionsConfig)
            }

        @Test
        fun `corrupt JSON in DataStore falls back to default`() =
            runTest {
                dataStore.edit { prefs ->
                    prefs[stringPreferencesKey("tool_permissions")] = "not-json"
                }

                val result = repository.getServerConfig()
                assertEquals(ToolPermissionsConfig(), result.toolPermissionsConfig)
            }

        @Test
        fun `updateToolEnabled toggle on then off`() =
            runTest {
                repository.updateToolEnabled("tap", false)
                var result = repository.getServerConfig()
                assertTrue(result.toolPermissionsConfig.disabledTools.contains("tap"))

                repository.updateToolEnabled("tap", true)
                result = repository.getServerConfig()
                assertFalse(result.toolPermissionsConfig.disabledTools.contains("tap"))
            }

        @Test
        fun `updateToolEnabled turns an off-by-default tool on then off`() =
            runTest {
                assertFalse(repository.getServerConfig().toolPermissionsConfig.isToolEnabled("wake_screen"))

                repository.updateToolEnabled("wake_screen", true)
                assertTrue(repository.getServerConfig().toolPermissionsConfig.isToolEnabled("wake_screen"))

                repository.updateToolEnabled("wake_screen", false)
                assertFalse(repository.getServerConfig().toolPermissionsConfig.isToolEnabled("wake_screen"))
            }

        @Test
        fun `permissions stored before an off-by-default tool existed have it disabled until it is turned on`() =
            runTest {
                dataStore.edit { prefs ->
                    prefs[stringPreferencesKey("tool_permissions")] =
                        "{\"disabledTools\":[\"tap\"],\"disabledParams\":{}}"
                }
                val stored = repository.getServerConfig().toolPermissionsConfig
                assertEquals(setOf("tap", "wake_screen"), stored.disabledTools)

                repository.updateToolEnabled("wake_screen", true)

                val turnedOn = repository.getServerConfig().toolPermissionsConfig
                assertEquals(setOf("tap"), turnedOn.disabledTools)
            }

        @Test
        fun `updateToolPermissionsConfig replaces the disabled tools, off-by-default ones included`() =
            runTest {
                repository.updateToolPermissionsConfig(ToolPermissionsConfig(disabledTools = setOf("tap")))

                val config = repository.getServerConfig().toolPermissionsConfig
                assertEquals(setOf("tap"), config.disabledTools)
            }

        @Test
        fun `updateParamEnabled toggle removes empty key`() =
            runTest {
                repository.updateParamEnabled("get_screen_state", "include_screenshot", false)
                var result = repository.getServerConfig()
                assertTrue(
                    result.toolPermissionsConfig.disabledParams.containsKey("get_screen_state"),
                )

                repository.updateParamEnabled("get_screen_state", "include_screenshot", true)
                result = repository.getServerConfig()
                assertFalse(
                    result.toolPermissionsConfig.disabledParams.containsKey("get_screen_state"),
                )
            }
    }

    @Nested
    @DisplayName("Builtin Location Permissions")
    inner class BuiltinLocationPermissionsTests {
        @Test
        fun `getBuiltinLocationPermissions returns empty map when no data`() =
            testScope.runTest {
                val result = repository.getBuiltinLocationPermissions()
                assertTrue(result.isEmpty())
            }

        @Test
        fun `updateBuiltinLocationAllowWrite persists and reads back`() =
            testScope.runTest {
                repository.updateBuiltinLocationAllowWrite("builtin:downloads", true)

                val result = repository.getBuiltinLocationPermissions()
                assertEquals(true, result["builtin:downloads"]?.allowWrite)
                assertEquals(false, result["builtin:downloads"]?.allowDelete)
            }

        @Test
        fun `updateBuiltinLocationAllowDelete persists and reads back`() =
            testScope.runTest {
                repository.updateBuiltinLocationAllowDelete("builtin:pictures", true)

                val result = repository.getBuiltinLocationPermissions()
                assertEquals(false, result["builtin:pictures"]?.allowWrite)
                assertEquals(true, result["builtin:pictures"]?.allowDelete)
            }

        @Test
        fun `multiple builtin permissions stored independently`() =
            testScope.runTest {
                repository.updateBuiltinLocationAllowWrite("builtin:downloads", true)
                repository.updateBuiltinLocationAllowDelete("builtin:pictures", true)
                repository.updateBuiltinLocationAllowWrite("builtin:music", true)
                repository.updateBuiltinLocationAllowDelete("builtin:music", true)

                val result = repository.getBuiltinLocationPermissions()
                assertEquals(3, result.size)
                assertEquals(BuiltinPermissions(allowWrite = true, allowDelete = false), result["builtin:downloads"])
                assertEquals(BuiltinPermissions(allowWrite = false, allowDelete = true), result["builtin:pictures"])
                assertEquals(BuiltinPermissions(allowWrite = true, allowDelete = true), result["builtin:music"])
            }

        @Test
        fun `malformed JSON returns empty map`() =
            testScope.runTest {
                // Write malformed JSON directly to the DataStore key
                dataStore.edit { prefs ->
                    prefs[stringPreferencesKey("builtin_location_permissions")] = "not valid json{{"
                }

                val result = repository.getBuiltinLocationPermissions()
                assertTrue(result.isEmpty())
            }

        @Test
        fun `serialized JSON matches expected format`() =
            testScope.runTest {
                repository.updateBuiltinLocationAllowWrite("builtin:downloads", true)

                // Read raw JSON from DataStore
                val prefs = dataStore.data.first()
                val json = prefs[stringPreferencesKey("builtin_location_permissions")]

                // Verify the JSON structure matches expected format
                assertTrue(json != null)
                assertTrue(json!!.contains("\"builtin:downloads\""))
                assertTrue(json.contains("\"allowWrite\":true"))
                assertTrue(json.contains("\"allowDelete\":false"))
            }
    }

    @Nested
    @DisplayName("auth model (oauth/bearer flags, signing secret, public URL override)")
    inner class AuthModel {
        private val bearerTokenKey = stringPreferencesKey("bearer_token")
        private val bearerTokenInitializedKey = booleanPreferencesKey("bearer_token_initialized")
        private val bearerTokenEnabledKey = booleanPreferencesKey("bearer_token_enabled")
        private val bearerTokenEnabledInitializedKey = booleanPreferencesKey("bearer_token_enabled_initialized")

        @Test
        fun `fresh install enables bearer with generated token and oauth enabled`() =
            testScope.runTest {
                val config = repository.getServerConfig()
                assertTrue(config.bearerTokenEnabled)
                assertTrue(config.bearerToken.isNotEmpty())
                assertTrue(config.oauthEnabled)
            }

        @Test
        fun `migration preserves enabled when existing token present`() =
            testScope.runTest {
                dataStore.edit { prefs ->
                    prefs[bearerTokenInitializedKey] = true
                    prefs[bearerTokenKey] = "existing-token"
                }
                assertTrue(repository.getServerConfig().bearerTokenEnabled)
            }

        @Test
        fun `migration disables when previously cleared`() =
            testScope.runTest {
                dataStore.edit { prefs ->
                    prefs[bearerTokenInitializedKey] = true
                    prefs[bearerTokenKey] = ""
                }
                val config = repository.getServerConfig()
                assertFalse(config.bearerTokenEnabled)
                assertEquals("", config.bearerToken)
            }

        @Test
        fun `migration is idempotent`() =
            testScope.runTest {
                dataStore.edit { prefs ->
                    prefs[bearerTokenEnabledInitializedKey] = true
                    prefs[bearerTokenEnabledKey] = false
                }
                assertFalse(repository.getServerConfig().bearerTokenEnabled)
            }

        @Test
        fun `migration with token but no initialized flag preserves token and enables`() =
            testScope.runTest {
                dataStore.edit { prefs -> prefs[bearerTokenKey] = "legacy-token" }
                val config = repository.getServerConfig()
                assertTrue(config.bearerTokenEnabled)
                assertEquals("legacy-token", config.bearerToken)
            }

        @Test
        fun `updateBearerTokenEnabled(true) generates token when empty`() =
            testScope.runTest {
                repository.updateBearerTokenEnabled(true)
                val config = repository.serverConfig.first()
                assertTrue(config.bearerTokenEnabled)
                assertTrue(config.bearerToken.isNotEmpty())
            }

        @Test
        fun `updateBearerTokenEnabled(false) keeps value`() =
            testScope.runTest {
                repository.updateBearerToken("keep-me")
                repository.updateBearerTokenEnabled(false)
                val config = repository.serverConfig.first()
                assertFalse(config.bearerTokenEnabled)
                assertEquals("keep-me", config.bearerToken)
            }

        @Test
        fun `re-enabling bearer with existing value does not regenerate`() =
            testScope.runTest {
                repository.updateBearerToken("original")
                repository.updateBearerTokenEnabled(false)
                repository.updateBearerTokenEnabled(true)
                assertEquals("original", repository.serverConfig.first().bearerToken)
            }

        @Test
        fun `getOrCreateJwtSigningSecret is stable`() =
            testScope.runTest {
                val first = repository.getOrCreateJwtSigningSecret()
                val second = repository.getOrCreateJwtSigningSecret()
                assertTrue(first.isNotEmpty())
                assertEquals(first, second)
            }

        @Test
        fun `updateOauthEnabled persists`() =
            testScope.runTest {
                repository.updateOauthEnabled(true)
                assertTrue(repository.serverConfig.first().oauthEnabled)
            }

        @Test
        fun `publicUrlOverride round-trips and validates`() =
            testScope.runTest {
                repository.updatePublicUrlOverride("https://example.com")
                assertEquals("https://example.com", repository.serverConfig.first().publicUrlOverride)

                assertEquals("", repository.validatePublicUrlOverride("").getOrNull())
                assertTrue(repository.validatePublicUrlOverride("https://host.example").isSuccess)
                assertTrue(repository.validatePublicUrlOverride("ftp://host.example").isFailure)
                assertTrue(repository.validatePublicUrlOverride("not a url").isFailure)
            }
    }

    @Nested
    @DisplayName("Privacy Mode")
    inner class PrivacyMode {
        @Test
        fun `privacy config defaults when unset`() =
            testScope.runTest {
                assertEquals(PrivacyModeConfig(), repository.getServerConfig().privacyModeConfig)
            }

        @Test
        fun `updatePrivacyModeEnabled persists`() =
            testScope.runTest {
                repository.updatePrivacyModeEnabled(true)
                assertTrue(
                    repository.serverConfig
                        .first()
                        .privacyModeConfig.enabled,
                )
                repository.updatePrivacyModeEnabled(false)
                assertFalse(
                    repository.serverConfig
                        .first()
                        .privacyModeConfig.enabled,
                )
            }

        @Test
        fun `updatePrivacyCategoryEnabled adds and removes from disabled set`() =
            testScope.runTest {
                repository.updatePrivacyCategoryEnabled(PiiCategory.NAMES, false)
                assertFalse(
                    repository.serverConfig
                        .first()
                        .privacyModeConfig
                        .isCategoryEnabled(PiiCategory.NAMES),
                )

                repository.updatePrivacyCategoryEnabled(PiiCategory.NAMES, true)
                assertTrue(
                    repository.serverConfig
                        .first()
                        .privacyModeConfig
                        .isCategoryEnabled(PiiCategory.NAMES),
                )
            }

        @Test
        fun `updatePrivacyRedactionMode and placeholder format persist`() =
            testScope.runTest {
                repository.updatePrivacyRedactionMode(RedactionMode.REDACT)
                repository.updatePrivacyPlaceholderFormat(PlaceholderFormat.NUMBERED)

                val config = repository.serverConfig.first().privacyModeConfig
                assertEquals(RedactionMode.REDACT, config.redactionMode)
                assertEquals(PlaceholderFormat.NUMBERED, config.placeholderFormat)
            }

        @Test
        fun `privacy benchmark estimate persists`() =
            testScope.runTest {
                assertEquals(null, repository.privacyBenchmarkEstimateSeconds.first())
                repository.updatePrivacyBenchmarkEstimateSeconds(1.5)
                assertEquals(1.5, repository.privacyBenchmarkEstimateSeconds.first())
            }

        @Test
        fun `privacy card dismissal persists and defaults to false`() =
            testScope.runTest {
                assertFalse(repository.privacyModeCardDismissed.first())
                repository.updatePrivacyModeCardDismissed(true)
                assertTrue(repository.privacyModeCardDismissed.first())
            }
    }

    @Nested
    @DisplayName("Limits")
    inner class LimitsTests {
        @Test
        fun `every limit defaults to its value and is not unlimited`() =
            testScope.runTest {
                val limits = repository.getServerConfig().limits
                Limit.entries.forEach { limit ->
                    assertEquals(limit.defaultValue, limits.limit(limit), limit.key)
                    assertFalse(limits.isUnlimited(limit), limit.key)
                }
            }

        @Test
        fun `updateLimit stores a finite value`() =
            testScope.runTest {
                assertEquals(Result.success(300), repository.updateLimit(Limit.PAGE_SIZE, 300))

                val limits = repository.getServerConfig().limits
                assertEquals(300, limits.limit(Limit.PAGE_SIZE))
                assertFalse(limits.isUnlimited(Limit.PAGE_SIZE))
            }

        @Test
        fun `updateLimit accepts a value above the old ceiling`() =
            testScope.runTest {
                assertEquals(Result.success(999_999), repository.updateLimit(Limit.SMS_BODY_CHARS, 999_999))
                assertEquals(999_999, repository.getServerConfig().limits.limit(Limit.SMS_BODY_CHARS))
            }

        @Test
        fun `updateLimit refuses a value below the minimum with a translated problem`() =
            testScope.runTest {
                val result = repository.updateLimit(Limit.PAGE_SIZE, 0)

                val problem = (result.exceptionOrNull() as InvalidSettingException).problem
                assertEquals(SettingProblem.Reason.LIMIT_OUT_OF_RANGE, problem.reason)
                assertEquals("Must be at least 1", problem.message)
                assertEquals(listOf(1), problem.args)
                assertEquals(Limit.PAGE_SIZE.defaultValue, repository.getServerConfig().limits.limit(Limit.PAGE_SIZE))
            }

        @Test
        fun `updateLimitUnlimited switches the limit and keeps its stored value`() =
            testScope.runTest {
                repository.updateLimit(Limit.PAGE_SIZE, 300).getOrThrow()

                repository.updateLimitUnlimited(Limit.PAGE_SIZE, true)
                assertTrue(repository.getServerConfig().limits.isUnlimited(Limit.PAGE_SIZE))
                assertEquals(null, repository.getServerConfig().limits.limit(Limit.PAGE_SIZE))

                repository.updateLimitUnlimited(Limit.PAGE_SIZE, false)
                assertFalse(repository.getServerConfig().limits.isUnlimited(Limit.PAGE_SIZE))
                assertEquals(300, repository.getServerConfig().limits.limit(Limit.PAGE_SIZE))
            }

        @Test
        fun `updateLimit clears the unlimited switch`() =
            testScope.runTest {
                repository.updateLimitUnlimited(Limit.PAGE_SIZE, true)

                repository.updateLimit(Limit.PAGE_SIZE, 150).getOrThrow()

                assertEquals(150, repository.getServerConfig().limits.limit(Limit.PAGE_SIZE))
                assertFalse(repository.getServerConfig().limits.isUnlimited(Limit.PAGE_SIZE))
            }

        @Test
        fun `a stored limit below the minimum falls back to its default`() =
            testScope.runTest {
                dataStore.edit { it[intPreferencesKey(Limit.PAGE_SIZE.key)] = 0 }

                assertEquals(Limit.PAGE_SIZE.defaultValue, repository.getServerConfig().limits.limit(Limit.PAGE_SIZE))
            }

        @Test
        fun `limit changes are logged including unlimited`() =
            testScope.runTest {
                repository.updateLimit(Limit.PAGE_SIZE, 300).getOrThrow()
                advanceTimeBy(SettingsChangeLogger.COALESCE_WINDOW_MS + 1)
                runCurrent()
                repository.updateLimitUnlimited(Limit.PAGE_SIZE, true)
                advanceTimeBy(SettingsChangeLogger.COALESCE_WINDOW_MS + 1)
                runCurrent()

                val messages = serverLogRepository.entries.map { it.message }
                assertEquals(
                    listOf(
                        "Limit page_size_limit changed from 200 to 300",
                        "Limit page_size_limit changed from 300 to Unlimited",
                    ),
                    messages,
                )
            }

        @Test
        fun `file size limit and download timeout store unlimited switches`() =
            testScope.runTest {
                repository.updateFileSizeLimitUnlimited(true)
                repository.updateDownloadTimeoutUnlimited(true)
                repository.updateToolCallIndicatorWaitUnlimited(true)

                val config = repository.getServerConfig()
                assertTrue(config.fileSizeLimitUnlimited)
                assertEquals(null, config.fileSizeLimit)
                assertTrue(config.downloadTimeoutUnlimited)
                assertEquals(null, config.downloadTimeout)
                assertTrue(config.toolCallIndicatorWaitUnlimited)
                assertEquals(null, config.toolCallIndicatorWait)

                repository.updateFileSizeLimitUnlimited(false)
                repository.updateDownloadTimeoutUnlimited(false)
                repository.updateToolCallIndicatorWaitUnlimited(false)

                val finite = repository.getServerConfig()
                assertFalse(finite.fileSizeLimitUnlimited)
                assertEquals(ServerConfig.DEFAULT_FILE_SIZE_LIMIT_MB, finite.fileSizeLimit)
                assertFalse(finite.downloadTimeoutUnlimited)
                assertEquals(ServerConfig.DEFAULT_DOWNLOAD_TIMEOUT_SECONDS, finite.downloadTimeout)
                assertFalse(finite.toolCallIndicatorWaitUnlimited)
                assertEquals(
                    ServerConfig.DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS,
                    finite.toolCallIndicatorWait,
                )
            }

        @Test
        fun `file size limit and download timeout accept values above the old ceilings`() =
            testScope.runTest {
                assertEquals(Result.success(501), repository.validateFileSizeLimit(501))
                assertEquals(Result.success(301), repository.validateDownloadTimeout(301))
            }
    }
}
