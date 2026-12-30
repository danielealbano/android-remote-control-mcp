package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import com.danielealbano.androidremotecontrolmcp.McpApplication
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.InvalidSettingException
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.data.model.toSettingErrorText
import com.danielealbano.androidremotecontrolmcp.data.repository.OAuthClientRepository
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.geo.GeoIpResolver
import com.danielealbano.androidremotecontrolmcp.mcp.CertificateManager
import com.danielealbano.androidremotecontrolmcp.mcp.HttpsMaterial
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.mcp.InFlightToolCalls
import com.danielealbano.androidremotecontrolmcp.mcp.McpListenerRules
import com.danielealbano.androidremotecontrolmcp.mcp.McpServer
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.AuthorizationCodeStore
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.JwtTokenService
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.OAuthApprovalCoordinator
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.OAuthHttpFetcher
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.OAuthServerDeps
import com.danielealbano.androidremotecontrolmcp.mcp.tools.McpToolUtils
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import com.danielealbano.androidremotecontrolmcp.privacy.ner.NerCache
import com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService
import com.danielealbano.androidremotecontrolmcp.services.accessibility.McpToolCallIndicators
import com.danielealbano.androidremotecontrolmcp.services.accessibility.ScreenStateObserver
import com.danielealbano.androidremotecontrolmcp.services.accessibility.ScreenStateSnapshotCache
import com.danielealbano.androidremotecontrolmcp.services.notifications.McpNotificationListenerService
import com.danielealbano.androidremotecontrolmcp.services.sharing.EphemeralFileLinkService
import com.danielealbano.androidremotecontrolmcp.services.shell.ShellLifecycle
import com.danielealbano.androidremotecontrolmcp.services.tunnel.TunnelManager
import com.danielealbano.androidremotecontrolmcp.ui.MainActivity
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CalendarPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.LanguageChangeCallback
import com.danielealbano.androidremotecontrolmcp.utils.NetworkUtils
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.autoStopText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import dagger.hilt.android.AndroidEntryPoint
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Foreground service that runs the MCP server (HTTP by default, optional HTTPS).
 *
 * Lifecycle:
 * 1. Started via intent from MainActivity (start/stop button)
 * 2. Calls startForeground() with persistent notification
 * 3. Reads configuration from SettingsRepository
 * 4. Creates and starts McpServer (Ktor HTTP, optionally HTTPS)
 * 5. Updates ServerStatus via companion-level StateFlow (collected by MainViewModel)
 * 6. On stop: gracefully shuts down server, clears singleton. The user stops it, or the service itself when nobody
 *    used the server for the time the user set (see [InactivityTimer])
 */
@AndroidEntryPoint
class McpServerService : Service() {
    @Inject lateinit var settingsRepository: SettingsRepository

    @Inject lateinit var certificateManager: CertificateManager

    @Inject lateinit var tunnelManager: TunnelManager

    @Inject lateinit var toolRegistration: McpToolRegistration

    @Inject lateinit var inFlightToolCalls: InFlightToolCalls

    @Inject lateinit var listenerRules: McpListenerRules

    @Inject lateinit var screenStateSnapshotCache: ScreenStateSnapshotCache

    @Inject lateinit var ephemeralFileLinkService: EphemeralFileLinkService

    @Inject lateinit var jwtTokenService: JwtTokenService

    @Inject lateinit var oauthClientRepository: OAuthClientRepository

    @Inject lateinit var authorizationCodeStore: AuthorizationCodeStore

    @Inject lateinit var approvalCoordinator: OAuthApprovalCoordinator

    @Inject lateinit var geoIpResolver: GeoIpResolver

    @Inject lateinit var oauthHttpFetcher: OAuthHttpFetcher

    @Inject lateinit var serverLogRepository: ServerLogRepository

    @Inject lateinit var privacyModeManager: PrivacyModeManager

    @Inject lateinit var pseudonymStore: PseudonymStore

    @Inject lateinit var nerCache: NerCache

    @Inject lateinit var shellLifecycle: ShellLifecycle

    @Inject lateinit var idempotencyStore: IdempotencyStore

    @Inject lateinit var inactivityTimer: InactivityTimer

    /** Config of the currently running server; used to build capability-link base URLs. */
    @Volatile
    private var activeConfig: ServerConfig? = null

    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serverActive = AtomicBoolean(false)
    private val startTracker = ServerStartTracker(coroutineScope, START_JOIN_TIMEOUT_MS)

    @Volatile
    private var mcpServer: McpServer? = null
    private var tunnelObserverJob: Job? = null
    private var approvalObserverJob: Job? = null

    @VisibleForTesting
    internal var toolCallIndicators: McpToolCallIndicators? = null

    private var screenStateObserver: ScreenStateObserver? = null

    /**
     * Tracks whether the LAST [onStartCommand] action was an explicit stop, or the service stopped itself because
     * nobody used the server. Lets [onDestroy] re-commit
     * `server_running=false` when the user explicitly stopped (a second bounded attempt in case the
     * first write in [onStartCommand] timed out), WITHOUT clearing the flag on an OEM/system kill —
     * where the last action was a start, so this stays `false` and the flag is left `true` for restart.
     */
    @Volatile
    private var lastIntentWasStop = false

    /** Posts the ongoing notification again in a new language, while started: Android keeps the old one. */
    @VisibleForTesting
    internal val notificationLanguages =
        LanguageChangeCallback { context ->
            context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, createNotification())
        }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.i(TAG, "McpServerService created")
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        startForeground(NOTIFICATION_ID, createNotification())

        when (intent?.action) {
            ACTION_STOP -> {
                stopForGood()
                return START_NOT_STICKY
            }

            ACTION_START, null -> {
                lastIntentWasStop = false
                notificationLanguages.register(this)
                persistServerRunning(settingsRepository, true)
                if (!serverActive.compareAndSet(false, true)) {
                    Log.w(TAG, "Server already starting or running, ignoring duplicate start request")
                } else {
                    startTracker.launch { startServer() }
                }
            }
        }

        return START_STICKY
    }

    /** Stops the service until something starts it again: an app update does not. */
    private fun stopForGood() {
        lastIntentWasStop = true
        // Stopping: a language change must not post the ongoing notification again
        notificationLanguages.unregister(this)
        persistServerRunning(settingsRepository, false)
        stopSelf()
    }

    /** Stops the server like the Stop button does, telling the user why: nobody used it for [limitMinutes]. */
    @VisibleForTesting
    internal fun stopAfterInactivity(limitMinutes: Int) {
        // Stopped meanwhile
        if (!serverActive.get() || lastIntentWasStop) return
        Log.i(TAG, "Not used for $limitMinutes minutes, stopping the server")
        serverLogRepository.log(ServerLogEntry.Type.SERVER, uiText(R.string.log_auto_stop, autoStopText(limitMinutes)))
        InactivityStopNotifier.post(this, limitMinutes)
        stopForGood()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        restartMcpServerIfForeground(this, _serverStatus.value is ServerStatus.Running)
        super.onTaskRemoved(rootIntent)
    }

    @Suppress("TooGenericExceptionCaught", "LongMethod")
    internal suspend fun startServer() {
        try {
            updateStatus(ServerStatus.Starting)
            InactivityStopNotifier.cancel(this)

            // getServerConfig() guarantees ensureAuthModelMigrated() has run before the server reads
            // the auth model (prevents the cleared-token-user open-server regression).
            val config = settingsRepository.getServerConfig()
            activeConfig = config
            // Listener settings the UI refuses to start with fail every other start (ADB, boot) the same way
            listenerRules.check(config).startProblem?.let { throw InvalidSettingException(it) }
            shellLifecycle.onServerStart()
            idempotencyStore.onServerStart()
            val toolNamePrefix = McpToolUtils.buildToolNamePrefix(config.deviceSlug)
            Log.i(
                TAG,
                "Starting MCP server with config: port=${config.port}, " +
                    "binding=${NetworkUtils.urlHost(config.bindHost)}, toolNamePrefix=$toolNamePrefix",
            )

            // Only get/create SSL keystore when HTTPS is enabled
            val keyStore =
                if (config.httpsEnabled) {
                    certificateManager.getOrCreateKeyStore(config)
                } else {
                    null
                }
            val keyStorePassword =
                if (config.httpsEnabled) {
                    certificateManager.getKeyStorePassword()
                } else {
                    null
                }

            // Create SDK Server instance and register all tools
            val sdkServer =
                Server(
                    serverInfo =
                        Implementation(
                            name = McpToolUtils.buildServerName(config.deviceSlug),
                            version = com.danielealbano.androidremotecontrolmcp.BuildConfig.VERSION_NAME,
                        ),
                    options =
                        ServerOptions(
                            capabilities =
                                ServerCapabilities(
                                    tools = ServerCapabilities.Tools(listChanged = false),
                                ),
                        ),
                )
            // Share the same permission checks as MainViewModel so server registration and the settings UI agree.
            // Do NOT use cameraProvider.isCameraPermissionGranted()/
            // isMicrophonePermissionGranted() or notificationProvider.isReady() here.
            val grantedOptionalPermissions =
                OptionalToolPermissions.grantedPermissions(
                    camera = PermissionUtils.isCameraPermissionGranted(this@McpServerService),
                    microphone = PermissionUtils.isMicrophonePermissionGranted(this@McpServerService),
                    location = PermissionUtils.isLocationPermissionGranted(this@McpServerService),
                    notificationListener =
                        PermissionUtils.isNotificationListenerEnabled(
                            this@McpServerService,
                            McpNotificationListenerService::class.java,
                        ),
                    contacts = PermissionUtils.isContactsPermissionGranted(this@McpServerService),
                    calls = CallsPermissions.isCallsPermissionGranted(this@McpServerService),
                    sms = SmsPermissions.isGranted(this@McpServerService),
                    calendar = CalendarPermissions.isCalendarPermissionGranted(this@McpServerService),
                    appList = AppListPermissions.status(this@McpServerService).allowsListing,
                )
            val effectivePerms =
                OptionalToolPermissions.effectivePermissions(
                    config.toolPermissionsConfig,
                    grantedOptionalPermissions,
                    callingSupported = CallsPermissions.isCallingSupported(this@McpServerService),
                    messagingSupported = SmsPermissions.isMessagingSupported(this@McpServerService),
                )
            // A start the teardown stopped waiting for must not turn the indicator on after its release
            currentCoroutineContext().ensureActive()
            screenStateObserver = startScreenStateObserver(this, config.screenAwakeTimeoutSeconds)
            val indicators =
                McpToolCallIndicators(
                    coroutineScope,
                    config.screenAwakeTimeoutSeconds,
                    config.toolCallIndicatorWaitSeconds,
                )
            toolCallIndicators = indicators
            toolRegistration.registerAll(
                sdkServer,
                toolNamePrefix,
                effectivePerms,
                config,
                indicators = indicators,
                currentBaseUrl = currentBaseUrl,
            )

            // Create and start the Ktor server
            mcpServer =
                McpServer(
                    config = config,
                    httpsMaterial = buildHttpsMaterial(keyStore, keyStorePassword),
                    mcpSdkServer = sdkServer,
                    ephemeralFileLinkService = ephemeralFileLinkService,
                    oauth =
                        OAuthServerDeps(
                            jwtTokenService = jwtTokenService,
                            oauthClientRepository = oauthClientRepository,
                            authorizationCodeStore = authorizationCodeStore,
                            approvalCoordinator = approvalCoordinator,
                            geoIpResolver = geoIpResolver,
                            httpFetcher = oauthHttpFetcher,
                        ),
                    serverLog = serverLogRepository,
                    inFlightToolCalls = inFlightToolCalls,
                    serverActivity = inactivityTimer,
                    localhostTunnelPort = listenerRules.tunnelListenerPort(config),
                )
            // Before the listeners, so the first tool call already counts
            val autoStopMinutes = config.autoStopAfterInactivityMinutes
            inactivityTimer.start(autoStopMinutes) { mainExecutor.execute { stopAfterInactivity(autoStopMinutes) } }
            mcpServer?.start()

            // Warm the geolocation DB off the request path so the first /authorize doesn't pay the
            // one-time gzip-inflate + mmap cost. Best-effort; a failure just leaves it lazy.
            coroutineScope.launch { geoIpResolver.resolve("8.8.8.8") }

            // Surface Privacy Mode readiness at start so the user learns of a failure now, not at the
            // first data-returning tool call. Off the request path; the result updates the manager status.
            if (config.privacyModeConfig.enabled) {
                coroutineScope.launch {
                    val message = privacyStatusLogMessage(privacyModeManager.selfCheck())
                    serverLogRepository.log(ServerLogEntry.Type.PRIVACY, message)
                }
            }

            updateStatus(runningStatus(config))

            // Start tunnel if remote access is enabled. Cloudflare/ngrok forward to http://localhost:<tunnel local
            // port>, served by the main listener or by the server's own plain HTTP loopback listener; the free E2E
            // tunnel has its own TLS listener.
            try {
                tunnelManager.start(config, requireNotNull(mcpServer))
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Failed to start tunnel (server continues without tunnel)", e)
            }

            // Observe tunnel status for logging
            tunnelObserverJob =
                coroutineScope.launch {
                    tunnelManager.tunnelStatus.collect { status ->
                        tunnelStatusLogMessage(status)?.let {
                            serverLogRepository.log(ServerLogEntry.Type.TUNNEL, it)
                        }
                        when (status) {
                            is TunnelStatus.Connected -> {
                                Log.i(
                                    TAG,
                                    "Tunnel connected: ${status.endpoints.joinToString { it.url }} " +
                                        "(provider: ${status.providerType})",
                                )
                            }

                            is TunnelStatus.Error -> {
                                Log.w(TAG, "Tunnel error: ${status.message}")
                            }

                            is TunnelStatus.Connecting -> {
                                Log.i(TAG, "Tunnel connecting...")
                            }

                            is TunnelStatus.Disconnected -> {
                                // No-op for initial state; logged at stop time
                            }
                        }
                    }
                }

            // Observe pending OAuth approvals and surface a single heads-up notification (the service
            // is already foregrounded by onStartCommand; this is a separate, collapsed notification).
            approvalObserverJob =
                coroutineScope.launch {
                    approvalCoordinator.observePending().collect { pending ->
                        if (pending.isEmpty()) {
                            OAuthApprovalNotifier.cancel(this@McpServerService)
                        } else {
                            OAuthApprovalNotifier.post(this@McpServerService, pending.size)
                        }
                    }
                }

            Log.i(TAG, "MCP server started successfully on ${NetworkUtils.urlHost(config.bindHost)}:${config.port}")
        } catch (e: Exception) {
            // A start cancelled by a teardown is not a start failure.
            currentCoroutineContext().ensureActive()
            // Each listener dispatches its cleanup to Main without blocking start cancellation.
            toolCallIndicators?.close()
            toolCallIndicators = null
            Log.e(TAG, "Failed to start MCP server", e)
            inactivityTimer.stop()
            screenStateObserver?.close()
            screenStateObserver = null
            // No server runs, so the indicator's window must not stay attached. Before the start slot is freed: a
            // new start replaces the registration's indicator, and a later release would turn its window off
            toolRegistration.releaseToolCallIndicator()
            // Free for a new start before the Error is published: the UI may start again as soon as it sees it
            serverActive.set(false)
            updateStatus(startFailureStatus(e))
        }
    }

    /**
     * Externally-reachable base URL for capability links: the tunnel URL when a tunnel is connected,
     * otherwise the URL of the main listener's address when bound to a specific IP, or else the device LAN URL
     * (`scheme://<device-ip>:<port>`).
     */
    private val currentBaseUrl: () -> String = {
        val tunnel = tunnelManager.tunnelStatus.value
        val tunnelUrl = (tunnel as? TunnelStatus.Connected)?.endpoints?.firstOrNull { it.valid }?.url
        tunnelUrl ?: fallbackBaseUrl(activeConfig, NetworkUtils.getDeviceIpAddress(applicationContext))
    }

    override fun onDestroy() {
        // A start still in progress would bring the server, the tunnel and the Privacy Mode model up after this
        // teardown: cancel it and wait for it (it stops at its next suspension point) before releasing anything.
        if (!startTracker.cancelAndAwait()) {
            Log.w(TAG, "Server start still running after ${START_JOIN_TIMEOUT_MS}ms; proceeding with shutdown")
        }
        toolCallIndicators?.close()
        toolCallIndicators = null
        screenStateObserver?.close()
        screenStateObserver = null
        screenStateSnapshotCache.clear()
        // The indicator's window stays attached while the server runs (see ToolCallIndicatorWindow): turn it off.
        // The removal is posted to the main thread, so it runs after this teardown, once the server has stopped
        toolRegistration.releaseToolCallIndicator()
        // Release the Privacy Mode model and clear session-scoped pseudonym/NER caches (never persisted).
        privacyModeManager.shutdown()
        pseudonymStore.clear()
        nerCache.clear()
        Log.i(TAG, "McpServerService destroying")
        updateStatus(ServerStatus.Stopping)

        // Second, later attempt to durably commit an explicit stop, in case the first bounded write in
        // onStartCommand timed out. Gated on lastIntentWasStop so an OEM/system kill (last action was a
        // start) never clears the flag — there the flag MUST stay true for restart-if-running.
        if (lastIntentWasStop) {
            persistServerRunning(settingsRepository, false)
        }

        // Cancel tunnel status observer before stopping the tunnel
        tunnelObserverJob?.cancel()
        tunnelObserverJob = null

        // Cancel the OAuth approval observer and clear any pending approval notification.
        approvalObserverJob?.cancel()
        approvalObserverJob = null
        OAuthApprovalNotifier.cancel(this)
        shellLifecycle.onServerStopping()
        idempotencyStore.onServerStopping()

        // Stop tunnel first (with ANR-safe timeout).
        // Worst-case blocking time: START_JOIN_TIMEOUT_MS (5s) + the stop flag write (2s) + TUNNEL_STOP_TIMEOUT_MS
        // (3s) + McpServer.stop: SDK close (SHUTDOWN_TIMEOUT_MS, 5s) + SHUTDOWN_GRACE_PERIOD_MS (1s) +
        // SHUTDOWN_TIMEOUT_MS (5s) + the Cloudflare/ngrok loopback listener or the free E2E tunnel's listener stop
        // (0.6s, never both) = ~22s total. This is well within the Android
        // service onDestroy ANR threshold (~200s), so blocking the main thread here is acceptable.
        stopTunnel()

        // Stop the Ktor server gracefully
        @Suppress("TooGenericExceptionCaught")
        try {
            mcpServer?.stop(
                gracePeriodMillis = SHUTDOWN_GRACE_PERIOD_MS,
                timeoutMillis = SHUTDOWN_TIMEOUT_MS,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error during server shutdown", e)
        }
        mcpServer = null
        serverActive.set(false)
        shellLifecycle.onServerStop()
        // After every tool call and shell command has ended, as the end of the last one sets an alarm. Until then a
        // server stopping because nobody used it refuses new tool calls
        inactivityTimer.stop()

        // Cancel coroutine scope
        coroutineScope.cancel()

        // Clear singleton
        instance = null

        updateStatus(ServerStatus.Stopped)
        notificationLanguages.unregister(this)
        Log.i(TAG, "McpServerService destroyed")

        super.onDestroy()
    }

    /** Stops the tunnel within [TUNNEL_STOP_TIMEOUT_MS]; a failure is logged and the shutdown goes on. */
    private fun stopTunnel() {
        @Suppress("TooGenericExceptionCaught")
        try {
            runBlocking {
                withTimeout(TUNNEL_STOP_TIMEOUT_MS) {
                    tunnelManager.stop()
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Log.w(TAG, "Tunnel stop timed out after ${TUNNEL_STOP_TIMEOUT_MS}ms, proceeding with shutdown", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping tunnel", e)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @VisibleForTesting
    internal fun updateStatus(status: ServerStatus) {
        _serverStatus.value = status
        serverLogRepository.log(ServerLogEntry.Type.SERVER, serverStatusLogMessage(status))
    }

    private fun createNotification(): Notification {
        val pendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        return NotificationCompat
            .Builder(this, McpApplication.MCP_SERVER_CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_mcp_server_title))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "MCP:ServerService"
        const val ACTION_START = "com.danielealbano.androidremotecontrolmcp.ACTION_START_MCP_SERVER"
        const val ACTION_STOP = "com.danielealbano.androidremotecontrolmcp.ACTION_STOP_MCP_SERVER"
        const val NOTIFICATION_ID = 1001
        const val SHUTDOWN_GRACE_PERIOD_MS = 1000L
        const val SHUTDOWN_TIMEOUT_MS = 5000L
        const val TUNNEL_STOP_TIMEOUT_MS = 3_000L
        const val START_JOIN_TIMEOUT_MS = 5_000L

        /**
         * Shared server status flow. Collected by MainViewModel to update the UI.
         * Uses a companion-level StateFlow so it survives service rebinding and is
         * accessible without requiring a bound service reference.
         */
        private val _serverStatus = MutableStateFlow<ServerStatus>(ServerStatus.Stopped)
        val serverStatus: StateFlow<ServerStatus> = _serverStatus.asStateFlow()

        @Volatile
        var instance: McpServerService? = null
            private set
    }
}

/** Builds the HTTPS [HttpsMaterial] when both the keystore and its password are present, else null. */
private fun buildHttpsMaterial(
    keyStore: KeyStore?,
    keyStorePassword: CharArray?,
): HttpsMaterial? =
    if (keyStore != null && keyStorePassword != null) {
        HttpsMaterial(keyStore, keyStorePassword)
    } else {
        null
    }

/**
 * The base URL of capability links without a connected tunnel: the main listener's address when it binds to a
 * specific IP, otherwise the device's LAN address ([deviceIp]) or, without one, the binding address.
 */
internal fun fallbackBaseUrl(
    config: ServerConfig?,
    deviceIp: String?,
): String {
    val scheme = if (config?.httpsEnabled == true) "https" else "http"
    val host =
        if (config != null && config.bindingAddress == BindingAddress.SPECIFIC) {
            config.bindHost
        } else {
            deviceIp ?: config?.bindingAddress?.address ?: "127.0.0.1"
        }
    val port = config?.port ?: ServerConfig.DEFAULT_PORT
    return "$scheme://${NetworkUtils.urlHost(host)}:$port"
}

/**
 * The status of a server started with [config]: where it listens, and the settings that apply only on a restart (HTTPS,
 * OAuth, the public URL override), so the UI can tell when the saved ones differ.
 */
internal fun runningStatus(config: ServerConfig): ServerStatus.Running =
    ServerStatus.Running(
        port = config.port,
        bindingAddress = config.bindHost,
        httpsEnabled = config.httpsEnabled,
        oauthEnabled = config.oauthEnabled,
        publicUrlOverride = config.publicUrlOverride,
    )

/** Server-log message for a [ServerStatus] transition. */
internal fun serverStatusLogMessage(status: ServerStatus): UiText =
    when (status) {
        ServerStatus.Starting -> {
            uiText(R.string.log_server_starting)
        }

        is ServerStatus.Running -> {
            uiText(R.string.log_server_started, NetworkUtils.urlHost(status.bindingAddress), "${status.port}")
        }

        ServerStatus.Stopping -> {
            uiText(R.string.log_server_stopping)
        }

        ServerStatus.Stopped -> {
            uiText(R.string.log_server_stopped)
        }

        is ServerStatus.Error -> {
            uiText(R.string.log_server_error, status.text)
        }
    }

/**
 * The status of a failed start: the problem of a setting in the user's language, an error from elsewhere as received,
 * and the app's own words when the error says nothing.
 */
internal fun startFailureStatus(error: Exception): ServerStatus.Error =
    error.message?.let { ServerStatus.Error(it, error.toSettingErrorText()) }
        ?: ServerStatus.Error("Unknown error starting server", uiText(R.string.server_error_unknown_start))

/** True while the server is starting or running (enrollment and rotation are refused then). */
internal fun isServerActive(status: ServerStatus): Boolean =
    when (status) {
        is ServerStatus.Starting, is ServerStatus.Running -> true
        else -> false
    }

/** Server-log message for a Privacy Mode self-check result at server start. */
internal fun privacyStatusLogMessage(status: PrivacyModeStatus): UiText =
    when (status) {
        is PrivacyModeStatus.Ready -> uiText(R.string.log_privacy_ready_model)
        is PrivacyModeStatus.ReadyDeterministicOnly -> uiText(R.string.log_privacy_ready_deterministic)
        is PrivacyModeStatus.Unavailable -> uiText(R.string.log_privacy_unavailable, status.text)
        is PrivacyModeStatus.Disabled -> uiText(R.string.log_privacy_disabled)
    }

/** Server-log message for a tunnel status transition; null when not logged by the observer. */
internal fun tunnelStatusLogMessage(status: TunnelStatus): UiText? =
    when (status) {
        TunnelStatus.Connecting -> uiText(R.string.log_tunnel_connecting)
        is TunnelStatus.Connected -> uiText(R.string.log_tunnel_connected, status.endpoints.joinToString { it.url })
        is TunnelStatus.Error -> uiText(R.string.log_tunnel_error, status.message)
        TunnelStatus.Disconnected -> null // Logged by TunnelManager.stop()
    }

private fun startScreenStateObserver(
    context: Context,
    timeoutSeconds: Int,
): ScreenStateObserver? =
    if (timeoutSeconds > 0) {
        McpAccessibilityService.observeScreenState(context).also { it.start() }
    } else {
        null
    }
