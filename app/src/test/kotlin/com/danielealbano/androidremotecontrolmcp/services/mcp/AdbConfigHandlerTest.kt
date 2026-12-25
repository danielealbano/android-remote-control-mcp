package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.CertificateSource
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.ShellLimit
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.services.shell.ShellAdbConfigApplier
import com.danielealbano.androidremotecontrolmcp.services.storage.StorageLocationProvider
import com.danielealbano.androidremotecontrolmcp.services.tunnel.arctunnel.ArcTunnelEnrollment
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerLogRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/**
 * Unit tests for [AdbConfigHandler], the logic delegate behind [AdbConfigReceiver].
 *
 * Tests verify that each intent extra is correctly parsed, validated,
 * and applied to the [SettingsRepository]. Android framework class [Intent]
 * is mocked via MockK. The handler is tested directly (no Hilt or
 * BroadcastReceiver lifecycle involved).
 */
@DisplayName("AdbConfigHandler")
class AdbConfigHandlerTest {
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var storageLocationProvider: StorageLocationProvider
    private lateinit var handler: AdbConfigHandler
    private lateinit var arcTunnelEnrollment: ArcTunnelEnrollment
    private lateinit var context: Context
    private val serverLog = RecordingServerLogRepository()

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0

        settingsRepository = mockk(relaxUnitFun = true)
        every { settingsRepository.validatePort(any()) } answers {
            val port = firstArg<Int>()
            if (port in ServerConfig.MIN_PORT..ServerConfig.MAX_PORT) {
                Result.success(port)
            } else {
                Result.failure(IllegalArgumentException("Port out of range"))
            }
        }
        every { settingsRepository.validateFileSizeLimit(any()) } answers {
            val limit = firstArg<Int>()
            if (limit >= ServerConfig.MIN_FILE_SIZE_LIMIT_MB) {
                Result.success(limit)
            } else {
                Result.failure(IllegalArgumentException("File size limit out of range"))
            }
        }
        every { settingsRepository.validateDownloadTimeout(any()) } answers {
            val seconds = firstArg<Int>()
            if (seconds >= ServerConfig.MIN_DOWNLOAD_TIMEOUT_SECONDS) {
                Result.success(seconds)
            } else {
                Result.failure(IllegalArgumentException("Timeout out of range"))
            }
        }
        coEvery { settingsRepository.updateLimit(any(), any()) } returns Result.success(1)
        coEvery { settingsRepository.updateLimitUnlimited(any(), any()) } returns Unit
        every { settingsRepository.validateCertificateHostname(any()) } answers {
            val hostname = firstArg<String>()
            if (hostname.isNotBlank()) Result.success(hostname) else Result.failure(IllegalArgumentException("Blank"))
        }
        every { settingsRepository.validateDeviceSlug(any()) } answers {
            val slug = firstArg<String>()
            if (slug.length <= ServerConfig.MAX_DEVICE_SLUG_LENGTH && ServerConfig.DEVICE_SLUG_PATTERN.matches(slug)) {
                Result.success(slug)
            } else {
                Result.failure(IllegalArgumentException("Invalid slug"))
            }
        }

        every { settingsRepository.validatePublicUrlOverride(any()) } answers {
            val url = firstArg<String>()
            when {
                url.isBlank() -> Result.success("")
                url.startsWith("http://") || url.startsWith("https://") -> Result.success(url)
                else -> Result.failure(IllegalArgumentException("Invalid URL"))
            }
        }

        storageLocationProvider = mockk(relaxUnitFun = true)
        coEvery { storageLocationProvider.isLocationAuthorized(any()) } returns false

        context = mockk(relaxed = true)
        arcTunnelEnrollment = mockk(relaxed = true)
        handler = newHandler()
    }

    private fun newHandler(): AdbConfigHandler {
        val isIpLiteral: (String) -> Boolean = { it in IP_LITERALS }
        val locations = storageLocationProvider
        return AdbConfigHandler(settingsRepository, locations, serverLog, arcTunnelEnrollment, isIpLiteral)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    /**
     * Creates a mock [Intent] with the given action and extras applied via the [block] lambda.
     * By default, [Intent.hasExtra] returns false for any key not explicitly set.
     */
    private fun createIntent(
        action: String,
        block: IntentBuilder.() -> Unit = {},
    ): Intent {
        val builder = IntentBuilder()
        builder.block()
        val intent = mockk<Intent>(relaxed = true)
        every { intent.action } returns action

        // Default: hasExtra returns false for all keys
        every { intent.hasExtra(any()) } returns false
        every { intent.getStringExtra(any()) } returns null
        every { intent.getIntExtra(any(), any()) } answers { secondArg() }
        every { intent.getBooleanExtra(any(), any()) } answers { secondArg() }

        // Apply overrides from builder
        for ((key, value) in builder.stringExtras) {
            every { intent.getStringExtra(key) } returns value
            every { intent.hasExtra(key) } returns true
        }
        for ((key, value) in builder.intExtras) {
            every { intent.getIntExtra(key, any()) } returns value
            every { intent.hasExtra(key) } returns true
        }
        for ((key, value) in builder.booleanExtras) {
            every { intent.getBooleanExtra(key, any()) } returns value
            every { intent.hasExtra(key) } returns true
        }

        return intent
    }

    // ─────────────────────────────────────────────────────────────────────
    // Configure action — individual setting tests
    // ─────────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("ACTION_CONFIGURE - Basic Settings")
    inner class ConfigureBasicTests {
        @Test
        @DisplayName("bearer_token is applied when provided")
        fun bearerTokenApplied() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BEARER_TOKEN, "my-test-token")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateBearerToken("my-test-token") }
            }

        @Test
        @DisplayName("shell extras are applied")
        fun shellExtrasApplied() =
            runTest {
                coEvery { settingsRepository.updateShellLimit(any(), any()) } returns Result.success(1)
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(ShellAdbConfigApplier.EXTRA_AUTO_ALLOW_ELEVATION, true)
                        int(ShellLimit.MAX_RUNNING_PROCESSES.key, 4)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateShellAutoAllowElevation(true) }
                coVerify { settingsRepository.updateShellLimit(ShellLimit.MAX_RUNNING_PROCESSES, 4) }
            }

        @Test
        @DisplayName("configure broadcast records ADB marker")
        fun configureRecordsMarker() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)

                val entries = serverLog.ofType(ServerLogEntry.Type.SETTINGS)
                assertEquals(1, entries.size)
                assertEquals("Configuration update received via ADB", entries.first().message)
            }

        @Test
        @DisplayName("empty bearer_token clears the stored token")
        fun emptyBearerTokenClears() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BEARER_TOKEN, "")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 1) { settingsRepository.updateBearerToken("") }
            }

        @Test
        @DisplayName("missing bearer_token extra leaves token untouched")
        fun missingBearerTokenExtraIgnored() =
            runTest {
                // Intent has other extras but no bearer_token: applyBearerToken's
                // `?: return` branch must keep the stored token untouched.
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_PORT, 9090)
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateBearerToken(any()) }
            }

        @Test
        @DisplayName("binding_address 0.0.0.0 maps to NETWORK")
        fun bindingAddressNetwork() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BINDING_ADDRESS, "0.0.0.0")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateBindingAddress(BindingAddress.NETWORK) }
            }

        @Test
        @DisplayName("binding_address 127.0.0.1 maps to LOCALHOST")
        fun bindingAddressLocalhost() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BINDING_ADDRESS, "127.0.0.1")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateBindingAddress(BindingAddress.LOCALHOST) }
            }

        @Test
        @DisplayName("binding_address with another IP literal selects SPECIFIC with that address")
        fun bindingAddressSpecific() =
            runTest {
                for (literal in IP_LITERALS) {
                    val intent =
                        createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                            string(AdbConfigHandler.EXTRA_BINDING_ADDRESS, " $literal ")
                        }
                    handler.handle(context, intent)
                    coVerifyOrder {
                        settingsRepository.updateSpecificBindAddress(literal)
                        settingsRepository.updateBindingAddress(BindingAddress.SPECIFIC)
                    }
                }
            }

        @Test
        @DisplayName("binding_address with a zone index selects SPECIFIC as given, for the start to refuse")
        fun bindingAddressSpecificWithZoneIndex() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BINDING_ADDRESS, "2001:db8::20%wlan0")
                    }
                handler.handle(context, intent)
                coVerifyOrder {
                    settingsRepository.updateSpecificBindAddress("2001:db8::20%wlan0")
                    settingsRepository.updateBindingAddress(BindingAddress.SPECIFIC)
                }
            }

        @Test
        @DisplayName("valid tunnel_local_port is applied")
        fun validTunnelLocalPortApplied() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_TUNNEL_LOCAL_PORT, 49200)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateTunnelLocalPort(49200) }
            }

        @Test
        @DisplayName("invalid tunnel_local_port is rejected")
        fun invalidTunnelLocalPortRejected() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_TUNNEL_LOCAL_PORT, 70000)
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateTunnelLocalPort(any()) }
            }

        @Test
        @DisplayName("valid port is applied")
        fun validPortApplied() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_PORT, 9090)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updatePort(9090) }
            }

        @Test
        @DisplayName("invalid port is rejected")
        fun invalidPortRejected() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_PORT, 0)
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updatePort(any()) }
            }

        @Test
        @DisplayName("auto_start_on_boot true is applied")
        fun autoStartTrue() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_AUTO_START_ON_BOOT, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateAutoStartOnBoot(true) }
            }

        @Test
        @DisplayName("auto_start_on_boot false is applied")
        fun autoStartFalse() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_AUTO_START_ON_BOOT, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateAutoStartOnBoot(false) }
            }

        @Test
        @DisplayName("auto_start_on_boot is not applied when extra is absent")
        fun autoStartAbsent() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateAutoStartOnBoot(any()) }
            }

        @Test
        @DisplayName("hide_from_recents true excludes existing app tasks from recents")
        fun hideFromRecentsTrue() =
            runTest {
                val task = mockk<ActivityManager.AppTask>(relaxed = true)
                val activityManager =
                    mockk<ActivityManager> {
                        every { appTasks } returns listOf(task)
                    }
                every { context.getSystemService(Context.ACTIVITY_SERVICE) } returns activityManager

                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_HIDE_FROM_RECENTS, true)
                    }
                handler.handle(context, intent)

                coVerify { settingsRepository.updateHideFromRecents(true) }
                verify { task.setExcludeFromRecents(true) }
            }

        @Test
        @DisplayName("hide_from_recents false includes existing app tasks in recents")
        fun hideFromRecentsFalse() =
            runTest {
                val task = mockk<ActivityManager.AppTask>(relaxed = true)
                val activityManager =
                    mockk<ActivityManager> {
                        every { appTasks } returns listOf(task)
                    }
                every { context.getSystemService(Context.ACTIVITY_SERVICE) } returns activityManager

                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_HIDE_FROM_RECENTS, false)
                    }
                handler.handle(context, intent)

                coVerify { settingsRepository.updateHideFromRecents(false) }
                verify { task.setExcludeFromRecents(false) }
            }

        @Test
        @DisplayName("hide_from_recents is not applied when extra is absent")
        fun hideFromRecentsAbsent() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateHideFromRecents(any()) }
            }

        @Test
        @DisplayName("https_enabled is applied")
        fun httpsEnabled() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_HTTPS_ENABLED, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateHttpsEnabled(true) }
            }

        @Test
        @DisplayName("certificate_source AUTO_GENERATED is applied")
        fun certificateSourceAutoGenerated() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CERTIFICATE_SOURCE, "AUTO_GENERATED")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCertificateSource(CertificateSource.AUTO_GENERATED) }
            }

        @Test
        @DisplayName("certificate_source CUSTOM is applied")
        fun certificateSourceCustom() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CERTIFICATE_SOURCE, "CUSTOM")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCertificateSource(CertificateSource.CUSTOM) }
            }

        @Test
        @DisplayName("invalid certificate_source is rejected")
        fun invalidCertificateSource() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CERTIFICATE_SOURCE, "INVALID")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateCertificateSource(any()) }
            }

        @Test
        @DisplayName("valid certificate_hostname is applied")
        fun validCertificateHostname() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CERTIFICATE_HOSTNAME, "my-host.local")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCertificateHostname("my-host.local") }
            }

        @Test
        @DisplayName("blank certificate_hostname is rejected")
        fun blankCertificateHostname() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CERTIFICATE_HOSTNAME, "")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateCertificateHostname(any()) }
            }
    }

    @Nested
    @DisplayName("ACTION_CONFIGURE - Tunnel Settings")
    inner class ConfigureTunnelTests {
        @Test
        @DisplayName("tunnel_enabled is applied")
        fun tunnelEnabled() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_TUNNEL_ENABLED, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateTunnelEnabled(true) }
            }

        @Test
        @DisplayName("tunnel_provider CLOUDFLARE is applied")
        fun tunnelProviderCloudflare() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TUNNEL_PROVIDER, "CLOUDFLARE")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateTunnelProvider(TunnelProviderType.CLOUDFLARE) }
            }

        @Test
        @DisplayName("tunnel_provider NGROK is applied")
        fun tunnelProviderNgrok() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TUNNEL_PROVIDER, "NGROK")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateTunnelProvider(TunnelProviderType.NGROK) }
            }

        @Test
        @DisplayName("invalid tunnel_provider is rejected")
        fun invalidTunnelProvider() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TUNNEL_PROVIDER, "WIREGUARD")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateTunnelProvider(any()) }
            }

        @Test
        @DisplayName("tunnel_provider hyphenated value is applied")
        fun tunnelProviderArcTunnel() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TUNNEL_PROVIDER, "android-remote-control-mcp-tunneld")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateTunnelProvider(TunnelProviderType.ARC_TUNNEL) }
            }

        @Test
        @DisplayName("tunnel_provider enum name ARC_TUNNEL is ignored")
        fun tunnelProviderEnumNameIgnored() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TUNNEL_PROVIDER, "ARC_TUNNEL")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateTunnelProvider(any()) }
            }

        @Test
        @DisplayName("arc_tunnel_base_address valid value is applied")
        fun arcTunnelBaseAddressApplied() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_ARC_TUNNEL_BASE_ADDRESS, "tunnel.example.org")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateArcTunnelBaseAddress("tunnel.example.org") }
            }

        @Test
        @DisplayName("arc_tunnel_base_address invalid value is ignored")
        fun arcTunnelBaseAddressInvalid() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_ARC_TUNNEL_BASE_ADDRESS, "not a host")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateArcTunnelBaseAddress(any()) }
            }

        @Test
        @DisplayName("arc_tunnel_status_check_enabled is applied")
        fun arcTunnelStatusCheckApplied() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_ARC_TUNNEL_STATUS_CHECK_ENABLED, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateArcTunnelStatusCheckEnabled(false) }
            }

        @Test
        @DisplayName("arc_tunnel_ct_check_enabled is applied")
        fun arcTunnelCtCheckApplied() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_ARC_TUNNEL_CT_CHECK_ENABLED, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateArcTunnelCtCheckEnabled(false) }
            }

        @Test
        @DisplayName("handleConfigure runs the migration before any write")
        fun migrationRunsFirst() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_TUNNEL_ENABLED, true)
                    }
                handler.handle(context, intent)
                coVerifyOrder {
                    settingsRepository.ensureAuthModelMigrated()
                    settingsRepository.updateTunnelEnabled(true)
                }
            }

        @Test
        @DisplayName("cloudflare_tunnel_mode FREE is applied")
        fun cloudflareTunnelModeFree() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_MODE, "FREE")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCloudflareTunnelMode(CloudflareTunnelMode.FREE) }
            }

        @Test
        @DisplayName("cloudflare_tunnel_mode TOKEN is applied")
        fun cloudflareTunnelModeToken() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_MODE, "TOKEN")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCloudflareTunnelMode(CloudflareTunnelMode.TOKEN) }
            }

        @Test
        @DisplayName("invalid cloudflare_tunnel_mode is rejected")
        fun invalidCloudflareTunnelMode() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_MODE, "INVALID")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateCloudflareTunnelMode(any()) }
            }

        @Test
        @DisplayName("cloudflare_tunnel_token is applied")
        fun cloudflareTunnelToken() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_TOKEN, "eyJhIjoidGVzdCJ9")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCloudflareTunnelToken("eyJhIjoidGVzdCJ9") }
            }

        @Test
        @DisplayName("empty cloudflare_tunnel_token is ignored")
        fun emptyCloudflareTunnelToken() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_TOKEN, "")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateCloudflareTunnelToken(any()) }
            }

        @Test
        @DisplayName("cloudflare_tunnel_extra_args is applied")
        fun cloudflareTunnelExtraArgs() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(
                            AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_EXTRA_ARGS,
                            "--edge region1.v2.argotunnel.com:7844",
                        )
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCloudflareTunnelExtraArgs("--edge region1.v2.argotunnel.com:7844") }
            }

        @Test
        @DisplayName("missing cloudflare_tunnel_extra_args leaves setting untouched")
        fun missingCloudflareTunnelExtraArgsIgnored() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_TOKEN, "eyJhIjoidGVzdCJ9")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateCloudflareTunnelExtraArgs(any()) }
            }

        @Test
        @DisplayName("cloudflare_tunnel_run_args is applied")
        fun cloudflareTunnelRunArgs() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(
                            AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_RUN_ARGS,
                            "--post-quantum",
                        )
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateCloudflareTunnelRunArgs("--post-quantum") }
            }

        @Test
        @DisplayName("missing cloudflare_tunnel_run_args leaves setting untouched")
        fun missingCloudflareTunnelRunArgsIgnored() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_CLOUDFLARE_TUNNEL_TOKEN, "eyJhIjoidGVzdCJ9")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateCloudflareTunnelRunArgs(any()) }
            }

        @Test
        @DisplayName("ngrok_authtoken is applied")
        fun ngrokAuthtoken() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_NGROK_AUTHTOKEN, "2abc_ngrok_token")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateNgrokAuthtoken("2abc_ngrok_token") }
            }

        @Test
        @DisplayName("ngrok_domain is applied")
        fun ngrokDomain() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_NGROK_DOMAIN, "my-app.ngrok-free.app")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateNgrokDomain("my-app.ngrok-free.app") }
            }
    }

    @Nested
    @DisplayName("ACTION_CONFIGURE - Storage and Misc Settings")
    inner class ConfigureStorageAndMiscTests {
        @Test
        @DisplayName("valid file_size_limit_mb is applied")
        fun validFileSizeLimit() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_FILE_SIZE_LIMIT_MB, 100)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateFileSizeLimit(100) }
            }

        @Test
        @DisplayName("invalid file_size_limit_mb is rejected")
        fun invalidFileSizeLimit() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_FILE_SIZE_LIMIT_MB, 0)
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateFileSizeLimit(any()) }
            }

        @Test
        @DisplayName("file_size_limit_unlimited is applied")
        fun fileSizeLimitUnlimited() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_FILE_SIZE_LIMIT_UNLIMITED, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateFileSizeLimitUnlimited(true) }
            }

        @Test
        @DisplayName("download_timeout_unlimited is applied")
        fun downloadTimeoutUnlimited() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_DOWNLOAD_TIMEOUT_UNLIMITED, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateDownloadTimeoutUnlimited(true) }
            }

        @Test
        @DisplayName("a limit value is applied")
        fun limitValue() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(Limit.PAGE_SIZE.key, 300)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateLimit(Limit.PAGE_SIZE, 300) }
            }

        @Test
        @DisplayName("a limit can be switched to unlimited")
        fun limitUnlimited() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(Limit.PAGE_SIZE.unlimitedKey, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateLimitUnlimited(Limit.PAGE_SIZE, true) }
            }

        @Test
        @DisplayName("an invalid limit value is reported and ignored")
        fun invalidLimitValue() =
            runTest {
                coEvery { settingsRepository.updateLimit(Limit.PAGE_SIZE, 0) } returns
                    Result.failure(IllegalArgumentException("Must be at least 1"))
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(Limit.PAGE_SIZE.key, 0)
                    }
                handler.handle(context, intent)
                verify { Log.w(any(), "Ignoring invalid page_size_limit 0: Must be at least 1") }
            }

        @Test
        @DisplayName("tool_call_indicator_wait_unlimited is applied")
        fun toolCallIndicatorWaitUnlimited() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_TOOL_CALL_INDICATOR_WAIT_UNLIMITED, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateToolCallIndicatorWaitUnlimited(true) }
            }

        @Test
        @DisplayName("allow_http_downloads is applied")
        fun allowHttpDownloads() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_ALLOW_HTTP_DOWNLOADS, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateAllowHttpDownloads(true) }
            }

        @Test
        @DisplayName("allow_unverified_https_certs is applied")
        fun allowUnverifiedHttpsCerts() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_ALLOW_UNVERIFIED_HTTPS_CERTS, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateAllowUnverifiedHttpsCerts(true) }
            }

        @Test
        @DisplayName("block_local_network_downloads is applied")
        fun blockLocalNetworkDownloads() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_BLOCK_LOCAL_NETWORK_DOWNLOADS, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateBlockLocalNetworkDownloads(true) }
            }

        @Test
        @DisplayName("auto_stop_after_inactivity_minutes takes any number, also one the slider does not offer")
        fun configuresAutoStop() =
            runTest {
                every { settingsRepository.validateAutoStopAfterInactivityMinutes(7) } returns Result.success(7)
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_AUTO_STOP_AFTER_INACTIVITY_MINUTES, 7)
                    }

                handler.handle(context, intent)

                coVerify(exactly = 1) { settingsRepository.updateAutoStopAfterInactivityMinutes(7) }
            }

        @Test
        @DisplayName("an invalid auto_stop_after_inactivity_minutes is ignored and logged")
        fun rejectsInvalidAutoStop() =
            runTest {
                every { settingsRepository.validateAutoStopAfterInactivityMinutes(-5) } returns
                    Result.failure(IllegalArgumentException("Negative"))
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_AUTO_STOP_AFTER_INACTIVITY_MINUTES, -5)
                    }

                handler.handle(context, intent)

                coVerify(exactly = 0) { settingsRepository.updateAutoStopAfterInactivityMinutes(any()) }
                verify { Log.w(any(), "Ignoring invalid auto_stop_after_inactivity_minutes -5: Negative") }
            }

        @Test
        @DisplayName("tool indicator can be disabled and its wait can be zero")
        fun configuresToolCallIndicator() =
            runTest {
                every { settingsRepository.validateToolCallIndicatorWaitSeconds(0) } returns Result.success(0)
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_TOOL_CALL_INDICATOR_ENABLED, false)
                        int(AdbConfigHandler.EXTRA_TOOL_CALL_INDICATOR_WAIT_SECONDS, 0)
                    }

                handler.handle(context, intent)

                coVerify { settingsRepository.updateToolCallIndicatorEnabled(false) }
                coVerify { settingsRepository.updateToolCallIndicatorWaitSeconds(0) }
            }

        @Test
        @DisplayName("ADB preserves a wait value between slider stops")
        fun keepsExactIndicatorWait() =
            runTest {
                every { settingsRepository.validateToolCallIndicatorWaitSeconds(17) } returns Result.success(17)
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_TOOL_CALL_INDICATOR_WAIT_SECONDS, 17)
                    }

                handler.handle(context, intent)

                coVerify(exactly = 1) { settingsRepository.updateToolCallIndicatorWaitSeconds(17) }
            }

        @Test
        @DisplayName("an invalid tool indicator wait is ignored and logged")
        fun rejectsInvalidIndicatorWait() =
            runTest {
                every { settingsRepository.validateToolCallIndicatorWaitSeconds(61) } returns
                    Result.failure(IllegalArgumentException("Wait out of range"))
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_TOOL_CALL_INDICATOR_WAIT_SECONDS, 61)
                    }

                handler.handle(context, intent)

                coVerify(exactly = 0) { settingsRepository.updateToolCallIndicatorWaitSeconds(any()) }
                coVerify(exactly = 0) { settingsRepository.updateToolCallIndicatorEnabled(any()) }
                verify { Log.w(any(), "Ignoring invalid tool_call_indicator_wait_seconds 61: Wait out of range") }
            }

        @Test
        @DisplayName("valid download_timeout_seconds is applied")
        fun validDownloadTimeout() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_DOWNLOAD_TIMEOUT_SECONDS, 120)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateDownloadTimeout(120) }
            }

        @Test
        @DisplayName("invalid download_timeout_seconds is rejected")
        fun invalidDownloadTimeout() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        int(AdbConfigHandler.EXTRA_DOWNLOAD_TIMEOUT_SECONDS, 5)
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateDownloadTimeout(any()) }
            }

        @Test
        @DisplayName("valid device_slug is applied")
        fun validDeviceSlug() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_DEVICE_SLUG, "my_pixel_9")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateDeviceSlug("my_pixel_9") }
            }

        @Test
        @DisplayName("invalid device_slug is rejected")
        fun invalidDeviceSlug() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_DEVICE_SLUG, "has spaces!")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateDeviceSlug(any()) }
            }

        @Test
        @DisplayName("empty device_slug is applied (clears the slug)")
        fun emptyDeviceSlug() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_DEVICE_SLUG, "")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateDeviceSlug("") }
            }
    }

    @Nested
    @DisplayName("ACTION_CONFIGURE - Composite and Edge Cases")
    inner class ConfigureCompositeTests {
        @Test
        @DisplayName("multiple settings are applied in single broadcast")
        fun multipleSettings() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BEARER_TOKEN, "token-123")
                        string(AdbConfigHandler.EXTRA_BINDING_ADDRESS, "0.0.0.0")
                        int(AdbConfigHandler.EXTRA_PORT, 3000)
                        boolean(AdbConfigHandler.EXTRA_AUTO_START_ON_BOOT, true)
                        boolean(AdbConfigHandler.EXTRA_TUNNEL_ENABLED, true)
                        string(AdbConfigHandler.EXTRA_TUNNEL_PROVIDER, "NGROK")
                        string(AdbConfigHandler.EXTRA_NGROK_AUTHTOKEN, "ngrok-token")
                    }
                handler.handle(context, intent)

                coVerify { settingsRepository.updateBearerToken("token-123") }
                coVerify { settingsRepository.updateBindingAddress(BindingAddress.NETWORK) }
                coVerify { settingsRepository.updatePort(3000) }
                coVerify { settingsRepository.updateAutoStartOnBoot(true) }
                coVerify { settingsRepository.updateTunnelEnabled(true) }
                coVerify { settingsRepository.updateTunnelProvider(TunnelProviderType.NGROK) }
                coVerify { settingsRepository.updateNgrokAuthtoken("ngrok-token") }
            }

        @Test
        @DisplayName("no extras leaves all settings unchanged")
        fun noExtras() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)

                coVerify(exactly = 0) { settingsRepository.updateBearerToken(any()) }
                coVerify(exactly = 0) { settingsRepository.updateBindingAddress(any()) }
                coVerify(exactly = 0) { settingsRepository.updatePort(any()) }
                coVerify(exactly = 0) { settingsRepository.updateAutoStartOnBoot(any()) }
                coVerify(exactly = 0) { settingsRepository.updateHideFromRecents(any()) }
                coVerify(exactly = 0) { settingsRepository.updateHttpsEnabled(any()) }
                coVerify(exactly = 0) { settingsRepository.updateCertificateSource(any()) }
                coVerify(exactly = 0) { settingsRepository.updateCertificateHostname(any()) }
                coVerify(exactly = 0) { settingsRepository.updateTunnelEnabled(any()) }
                coVerify(exactly = 0) { settingsRepository.updateTunnelProvider(any()) }
                coVerify(exactly = 0) { settingsRepository.updateNgrokAuthtoken(any()) }
                coVerify(exactly = 0) { settingsRepository.updateNgrokDomain(any()) }
                coVerify(exactly = 0) { settingsRepository.updateFileSizeLimit(any()) }
                coVerify(exactly = 0) { settingsRepository.updateAllowHttpDownloads(any()) }
                coVerify(exactly = 0) { settingsRepository.updateAllowUnverifiedHttpsCerts(any()) }
                coVerify(exactly = 0) { settingsRepository.updateBlockLocalNetworkDownloads(any()) }
                coVerify(exactly = 0) { settingsRepository.updateDownloadTimeout(any()) }
                coVerify(exactly = 0) { settingsRepository.updateAutoStopAfterInactivityMinutes(any()) }
                coVerify(exactly = 0) { settingsRepository.updateToolCallIndicatorEnabled(any()) }
                coVerify(exactly = 0) { settingsRepository.updateToolCallIndicatorWaitSeconds(any()) }
                coVerify(exactly = 0) { settingsRepository.updateDeviceSlug(any()) }
                coVerify(exactly = 0) { settingsRepository.updateToolPermissionsConfig(any()) }
            }

        @Test
        @DisplayName("valid JSON with disabledTools updates config")
        fun validJsonWithDisabledToolsUpdatesConfig() =
            runTest {
                val json = """{"disabledTools":["tap","swipe"],"disabledParams":{}}"""
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TOOL_PERMISSIONS, json)
                    }
                handler.handle(context, intent)
                coVerify {
                    settingsRepository.updateToolPermissionsConfig(
                        ToolPermissionsConfig(disabledTools = setOf("tap", "swipe")),
                    )
                }
            }

        @Test
        @DisplayName("valid JSON with disabledParams updates config")
        fun validJsonWithDisabledParamsUpdatesConfig() =
            runTest {
                val json =
                    """{"disabledTools":[],"disabledParams":{"get_screen_state":["include_screenshot"]}}"""
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TOOL_PERMISSIONS, json)
                    }
                handler.handle(context, intent)
                coVerify {
                    settingsRepository.updateToolPermissionsConfig(
                        ToolPermissionsConfig(
                            disabledTools = emptySet(),
                            disabledParams = mapOf("get_screen_state" to setOf("include_screenshot")),
                        ),
                    )
                }
            }

        @Test
        @DisplayName("invalid JSON does not update config")
        fun invalidJsonDoesNotUpdateConfig() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_TOOL_PERMISSIONS, "not json")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateToolPermissionsConfig(any()) }
            }

        @Test
        @DisplayName("absent tool_permissions extra is no-op")
        fun absentToolPermissionsIsNoOp() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateToolPermissionsConfig(any()) }
            }

        @Test
        @DisplayName("a binding_address that is not an IP literal is rejected")
        fun unrecognizedBindingAddressRejected() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_BINDING_ADDRESS, "phone.local")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateBindingAddress(any()) }
                coVerify(exactly = 0) { settingsRepository.updateSpecificBindAddress(any()) }
            }

        @Test
        @DisplayName("empty ngrok_authtoken is ignored")
        fun emptyNgrokAuthtokenIgnored() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_NGROK_AUTHTOKEN, "")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateNgrokAuthtoken(any()) }
            }

        @Test
        @DisplayName("absent ngrok_domain does not update setting")
        fun absentNgrokDomain() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_NGROK_AUTHTOKEN, "some-token")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateNgrokDomain(any()) }
            }

        @Test
        @DisplayName("https_enabled false is applied")
        fun httpsEnabledFalse() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_HTTPS_ENABLED, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateHttpsEnabled(false) }
            }

        @Test
        @DisplayName("tunnel_enabled false is applied")
        fun tunnelEnabledFalse() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_TUNNEL_ENABLED, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateTunnelEnabled(false) }
            }

        @Test
        @DisplayName("allow_http_downloads false is applied")
        fun allowHttpDownloadsFalse() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_ALLOW_HTTP_DOWNLOADS, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateAllowHttpDownloads(false) }
            }

        @Test
        @DisplayName("allow_unverified_https_certs false is applied")
        fun allowUnverifiedHttpsCertsFalse() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_ALLOW_UNVERIFIED_HTTPS_CERTS, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateAllowUnverifiedHttpsCerts(false) }
            }

        @Test
        @DisplayName("block_local_network_downloads false is applied")
        fun blockLocalNetworkDownloadsFalse() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_BLOCK_LOCAL_NETWORK_DOWNLOADS, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateBlockLocalNetworkDownloads(false) }
            }
    }

    // ─────────────────────────────────────────────────────────────────────
    // Start / Stop server actions
    // ─────────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("ACTION_START_SERVER")
    inner class StartServerTests {
        @Test
        @DisplayName("start server sends startForegroundService intent")
        fun startServerSendsIntent() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_START_SERVER)
                handler.handle(context, intent)
                verify(exactly = 1) { context.startForegroundService(any()) }
                verify(exactly = 0) { context.startService(any()) }
            }
    }

    @Nested
    @DisplayName("ACTION_STOP_SERVER")
    inner class StopServerTests {
        @Test
        @DisplayName("stop server sends startForegroundService intent")
        fun stopServerSendsIntent() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_STOP_SERVER)
                handler.handle(context, intent)
                verify(exactly = 1) { context.startForegroundService(any()) }
                verify(exactly = 0) { context.startService(any()) }
            }
    }

    // ─────────────────────────────────────────────────────────────────────
    // Unknown action
    // ─────────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("Unknown action")
    inner class UnknownActionTests {
        @Test
        @DisplayName("unknown action is ignored without side effects")
        fun unknownActionIgnored() =
            runTest {
                val intent = createIntent("com.example.UNKNOWN_ACTION")
                handler.handle(context, intent)

                coVerify(exactly = 0) { settingsRepository.updateBearerToken(any()) }
                verify(exactly = 0) { context.startForegroundService(any()) }
                verify(exactly = 0) { context.startService(any()) }
            }
    }

    // ─────────────────────────────────────────────────────────────────────
    // Storage Location Permissions
    // ─────────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("Storage Location Permissions")
    inner class StorageLocationPermissionsTests {
        @Test
        @DisplayName("configure with storage_location_id and storage_allow_write updates")
        fun storageAllowWriteUpdates() =
            runTest {
                coEvery { storageLocationProvider.isLocationAuthorized("loc1") } returns true
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_STORAGE_LOCATION_ID, "loc1")
                        boolean(AdbConfigHandler.EXTRA_STORAGE_ALLOW_WRITE, true)
                    }
                handler.handle(context, intent)
                coVerify { storageLocationProvider.updateLocationAllowWrite("loc1", true) }
            }

        @Test
        @DisplayName("configure with storage_location_id and storage_allow_delete updates")
        fun storageAllowDeleteUpdates() =
            runTest {
                coEvery { storageLocationProvider.isLocationAuthorized("loc1") } returns true
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_STORAGE_LOCATION_ID, "loc1")
                        boolean(AdbConfigHandler.EXTRA_STORAGE_ALLOW_DELETE, true)
                    }
                handler.handle(context, intent)
                coVerify { storageLocationProvider.updateLocationAllowDelete("loc1", true) }
            }

        @Test
        @DisplayName("configure with unknown storage_location_id logs and skips")
        fun unknownStorageLocationSkips() =
            runTest {
                coEvery { storageLocationProvider.isLocationAuthorized("unknown-loc") } returns false
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_STORAGE_LOCATION_ID, "unknown-loc")
                        boolean(AdbConfigHandler.EXTRA_STORAGE_ALLOW_WRITE, true)
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { storageLocationProvider.updateLocationAllowWrite(any(), any()) }
                coVerify(exactly = 0) { storageLocationProvider.updateLocationAllowDelete(any(), any()) }
            }

        @Test
        @DisplayName("configure without storage_location_id skips")
        fun noStorageLocationIdSkips() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)
                coVerify(exactly = 0) { storageLocationProvider.updateLocationAllowWrite(any(), any()) }
                coVerify(exactly = 0) { storageLocationProvider.updateLocationAllowDelete(any(), any()) }
            }

        @Test
        @DisplayName("configure with builtin location ID works")
        fun builtinLocationIdWorks() =
            runTest {
                coEvery { storageLocationProvider.isLocationAuthorized("builtin:downloads") } returns true
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_STORAGE_LOCATION_ID, "builtin:downloads")
                        boolean(AdbConfigHandler.EXTRA_STORAGE_ALLOW_WRITE, true)
                        boolean(AdbConfigHandler.EXTRA_STORAGE_ALLOW_DELETE, true)
                    }
                handler.handle(context, intent)
                coVerify { storageLocationProvider.updateLocationAllowWrite("builtin:downloads", true) }
                coVerify { storageLocationProvider.updateLocationAllowDelete("builtin:downloads", true) }
            }
    }

    @Nested
    @DisplayName("Auth flags + public URL override")
    inner class AuthFlagsTests {
        @Test
        @DisplayName("applies oauth_enabled extra")
        fun appliesOauthEnabled() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_OAUTH_ENABLED, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateOauthEnabled(true) }
            }

        @Test
        @DisplayName("applies bearer_token_enabled extra")
        fun appliesBearerTokenEnabled() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        boolean(AdbConfigHandler.EXTRA_BEARER_TOKEN_ENABLED, false)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateBearerTokenEnabled(false) }
            }

        @Test
        @DisplayName("applies valid public_url_override")
        fun appliesValidPublicUrlOverride() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_PUBLIC_URL_OVERRIDE, "https://pinned.example")
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updatePublicUrlOverride("https://pinned.example") }
            }

        @Test
        @DisplayName("ignores invalid public_url_override")
        fun ignoresInvalidPublicUrlOverride() =
            runTest {
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_PUBLIC_URL_OVERRIDE, "not a url")
                    }
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updatePublicUrlOverride(any()) }
            }

        @Test
        @DisplayName("absent auth-flag extras are no-ops")
        fun absentAuthFlagsNoOp() =
            runTest {
                val intent = createIntent(AdbConfigReceiver.ACTION_CONFIGURE)
                handler.handle(context, intent)
                coVerify(exactly = 0) { settingsRepository.updateOauthEnabled(any()) }
                coVerify(exactly = 0) { settingsRepository.updateBearerTokenEnabled(any()) }
                coVerify(exactly = 0) { settingsRepository.updatePublicUrlOverride(any()) }
            }
    }

    @Nested
    @DisplayName("Free E2E tunnel enrollment")
    inner class ArcTunnelEnrollTests {
        @Test
        @DisplayName("arc_tunnel_enroll true requests enrollment with the applied base address")
        fun enrollRequested() =
            runTest {
                coEvery { settingsRepository.getServerConfig() } returns
                    ServerConfig(arcTunnelBaseAddress = "tunnel.example.org")
                val intent =
                    createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                        string(AdbConfigHandler.EXTRA_ARC_TUNNEL_BASE_ADDRESS, "tunnel.example.org")
                        boolean(AdbConfigHandler.EXTRA_ARC_TUNNEL_ENROLL, true)
                    }
                handler.handle(context, intent)
                coVerify { settingsRepository.updateArcTunnelBaseAddress("tunnel.example.org") }
                verify { arcTunnelEnrollment.requestEnroll(match { it.baseAddress == "tunnel.example.org" }) }
            }

        @Test
        @DisplayName("arc_tunnel_enroll absent does nothing")
        fun enrollAbsent() =
            runTest {
                handler.handle(context, createIntent(AdbConfigReceiver.ACTION_CONFIGURE))
                verify(exactly = 0) { arcTunnelEnrollment.requestEnroll(any()) }
            }

        @Test
        @DisplayName("arc_tunnel_enroll is ignored while the server runs")
        fun enrollIgnoredWhileRunning() =
            runTest {
                mockkObject(McpServerService.Companion)
                try {
                    every { McpServerService.serverStatus } returns
                        MutableStateFlow(
                            ServerStatus.Running(
                                port = 8080,
                                bindingAddress = "127.0.0.1",
                                oauthEnabled = true,
                                publicUrlOverride = "",
                            ),
                        )
                    val intent =
                        createIntent(AdbConfigReceiver.ACTION_CONFIGURE) {
                            boolean(AdbConfigHandler.EXTRA_ARC_TUNNEL_ENROLL, true)
                        }
                    handler.handle(context, intent)
                    verify(exactly = 0) { arcTunnelEnrollment.requestEnroll(any()) }
                } finally {
                    unmockkObject(McpServerService.Companion)
                }
            }
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test helpers
    // ─────────────────────────────────────────────────────────────────────

    private class IntentBuilder {
        val stringExtras = mutableMapOf<String, String>()
        val intExtras = mutableMapOf<String, Int>()
        val booleanExtras = mutableMapOf<String, Boolean>()

        fun string(
            key: String,
            value: String,
        ) {
            stringExtras[key] = value
        }

        fun int(
            key: String,
            value: Int,
        ) {
            intExtras[key] = value
        }

        fun boolean(
            key: String,
            value: Boolean,
        ) {
            booleanExtras[key] = value
        }
    }

    private companion object {
        val IP_LITERALS = setOf("192.168.1.100", "2001:db8::20")
    }
}
