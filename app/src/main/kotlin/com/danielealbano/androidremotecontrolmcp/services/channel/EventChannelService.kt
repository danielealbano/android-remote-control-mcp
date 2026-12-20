package com.danielealbano.androidremotecontrolmcp.services.channel

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelConnectionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsPlatform
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.CallEventListener
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.NotificationEventListener
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.SmsEventListener
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.WifiEventListener
import com.danielealbano.androidremotecontrolmcp.services.channel.listeners.shouldRunCallEvents
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.LanguageChangeCallback
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class EventChannelService : Service() {
    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var eventDispatcher: EventDispatcher

    @Inject
    lateinit var geofenceController: GeofenceChannelController

    @Inject
    lateinit var serverLogRepository: ServerLogRepository

    @Inject
    lateinit var privacyToolGate: PrivacyToolGate

    @Inject
    lateinit var callsPlatform: CallsPlatform

    @Inject
    lateinit var callsManager: CallsManager

    @Inject
    lateinit var callPartyResolver: CallPartyResolver

    private var notificationEventListener: NotificationEventListener? = null

    @VisibleForTesting
    internal var wifiEventListener: WifiEventListener? = null
    private var callEventListener: CallEventListener? = null
    private var smsEvents: SmsEventListener? = null

    /** Set right after the listeners start, cleared on stop: [ACTION_REFRESH_SOURCES] is ignored while false. */
    @VisibleForTesting
    @Volatile
    internal var listenersStarted = false

    /** The type of the last [startForeground]. */
    @VisibleForTesting
    @Volatile
    internal var foregroundServiceType = 0

    @Volatile
    private var startLogged = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var channelJob: Job? = null

    /** Posts the ongoing notification again in a new language, while the channel runs: Android keeps the old one. */
    @VisibleForTesting
    internal val notificationLanguages =
        LanguageChangeCallback { context ->
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            notificationManager.notify(NOTIFICATION_ID, buildForegroundNotification())
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent.getBooleanExtra(EXTRA_FROM_UI, false))
            ACTION_STOP -> handleStop()
            ACTION_GEOFENCE_EVENT -> geofenceController.handleGeofenceIntent(intent)
            ACTION_REFRESH_SOURCES -> handleRefresh()
        }
        return START_STICKY
    }

    private fun handleStart(fromUi: Boolean) {
        // A boot start and a manual start can overlap before the first health check finishes.
        if (channelJob?.isActive == true) return
        val type = channelServiceTypeFor(fromUi)
        startForeground(NOTIFICATION_ID, buildForegroundNotification(), type)
        foregroundServiceType = type
        notificationLanguages.register(this)

        channelJob =
            serviceScope.launch {
                val config = settingsRepository.getEventChannelConfig()
                if (config.endpointUrl.isBlank()) {
                    Logger.e(TAG, "Cannot start: endpoint URL is empty")
                    serverLogRepository.log(ServerLogEntry.Type.CHANNEL, CHANNEL_START_FAILED_LOG_MESSAGE)
                    notificationLanguages.unregister(this@EventChannelService)
                    stopSelf()
                    return@launch
                }

                eventDispatcher.start(config.endpointUrl, config.authToken)
                startLogged = true
                serverLogRepository.log(ServerLogEntry.Type.CHANNEL, channelStartedLogMessage(config.endpointUrl))

                // Immediate health check on start
                eventDispatcher.healthCheck()

                launch {
                    eventDispatcher.connectionStatus.collect { _serviceStatus.value = it }
                }

                // Periodic health check every 30 seconds
                launch {
                    while (true) {
                        kotlinx.coroutines.delay(HEALTH_CHECK_INTERVAL_MS)
                        eventDispatcher.healthCheck()
                    }
                }

                startListeners(config)
                listenersStarted = true
                geofenceController.onChannelStarted(eventDispatcher, serviceScope)

                settingsRepository.eventChannelConfig.collect { newConfig ->
                    if (!newConfig.enabled) {
                        handleStop()
                        return@collect
                    }
                    reconfigureListeners(newConfig)
                }
            }
    }

    // Re-reads the sources (a permission granted while the channel runs) and moves a channel started at boot to the
    // location type once the app is open
    private fun handleRefresh() {
        if (!listenersStarted) return
        serviceScope.launch {
            reconfigureListeners(settingsRepository.getEventChannelConfig())
            val type = channelServiceTypeFor(fromUi = true)
            if (type != foregroundServiceType) {
                try {
                    startForeground(NOTIFICATION_ID, buildForegroundNotification(), type)
                    foregroundServiceType = type
                } catch (e: SecurityException) {
                    Logger.w(TAG, "Foreground service type unchanged: ${e.javaClass.simpleName}")
                }
            }
            // Android hides the SSID without location access, so a network connected meanwhile is reported now
            wifiEventListener?.refreshConnectionState()
        }
    }

    private fun handleStop() {
        channelJob?.cancel()
        channelJob = null
        listenersStarted = false
        notificationEventListener?.stop()
        notificationEventListener = null
        wifiEventListener?.stop()
        wifiEventListener = null
        callEventListener?.stop()
        smsEvents?.stop()
        smsEvents = null
        callEventListener = null
        geofenceController.onChannelStopped()
        eventDispatcher.stop()
        _serviceStatus.value = ChannelConnectionStatus.Idle
        // Stopped: a language change must not post the ongoing notification again
        notificationLanguages.unregister(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startListeners(config: EventChannelConfig) {
        updateSmsEvents(config)
        if (config.notifications.enabled) {
            notificationEventListener = NotificationEventListener(eventDispatcher, serviceScope, privacyToolGate)
            notificationEventListener?.start(config.notifications)
        }
        if (config.wifi.enabled) {
            wifiEventListener = WifiEventListener(eventDispatcher, serviceScope)
            wifiEventListener?.start(config.wifi, applicationContext)
        }
        if (runsCallEvents(config)) {
            callEventListener =
                CallEventListener(eventDispatcher, serviceScope, callsPlatform, callsManager, callPartyResolver)
            callEventListener?.start(config.calls)
        }
    }

    private fun updateSmsEvents(config: EventChannelConfig) {
        if (!config.smsEnabled || !SmsPermissions.isGranted(this)) {
            smsEvents?.stop()
            smsEvents = null
        } else if (smsEvents == null) {
            smsEvents = SmsEventListener(this, eventDispatcher, serviceScope, privacyToolGate, callPartyResolver)
            smsEvents?.start()
        }
    }

    private fun reconfigureListeners(config: EventChannelConfig) {
        updateSmsEvents(config)
        // Notification listener
        if (config.notifications.enabled && notificationEventListener == null) {
            notificationEventListener = NotificationEventListener(eventDispatcher, serviceScope, privacyToolGate)
            notificationEventListener?.start(config.notifications)
        } else if (!config.notifications.enabled) {
            notificationEventListener?.stop()
            notificationEventListener = null
        } else {
            notificationEventListener?.updateConfig(config.notifications)
        }
        // WiFi listener
        if (config.wifi.enabled && wifiEventListener == null) {
            wifiEventListener = WifiEventListener(eventDispatcher, serviceScope)
            wifiEventListener?.start(config.wifi, applicationContext)
        } else if (!config.wifi.enabled) {
            wifiEventListener?.stop()
            wifiEventListener = null
        } else {
            wifiEventListener?.updateConfig(config.wifi)
        }
        // Calls listener
        val runCalls = runsCallEvents(config)
        if (runCalls && callEventListener == null) {
            callEventListener =
                CallEventListener(eventDispatcher, serviceScope, callsPlatform, callsManager, callPartyResolver)
            callEventListener?.start(config.calls)
        } else if (!runCalls) {
            callEventListener?.stop()
            callEventListener = null
        } else {
            callEventListener?.updateConfig(config.calls)
        }
        // Geofence config is observed independently by the GeofenceChannelController (gms); nothing to do here.
    }

    // Checked on the service itself, never on applicationContext
    private fun runsCallEvents(config: EventChannelConfig): Boolean {
        val permitted = CallsPermissions.isCallsPermissionGranted(this)
        val callingSupported = CallsPermissions.isCallingSupported(this)
        if (config.calls.enabled && !(permitted && callingSupported)) {
            Logger.w(TAG, "Call events not started: permitted=$permitted callingSupported=$callingSupported")
        }
        return shouldRunCallEvents(config.calls, permitted, callingSupported)
    }

    private fun buildForegroundNotification(): Notification =
        Notification
            .Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_event_channel_title))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .build()

    override fun onDestroy() {
        // Stop listeners BEFORE cancelling scope — listeners may launch cleanup coroutines
        listenersStarted = false
        notificationEventListener?.stop()
        wifiEventListener?.stop()
        smsEvents?.stop()
        smsEvents = null
        callEventListener?.stop()
        geofenceController.onChannelStopped()
        eventDispatcher.stop()
        if (startLogged) {
            serverLogRepository.log(ServerLogEntry.Type.CHANNEL, CHANNEL_STOPPED_LOG_MESSAGE)
            startLogged = false
        }
        serviceScope.cancel()
        notificationLanguages.unregister(this)
        _serviceStatus.value = ChannelConnectionStatus.Idle
        Logger.i(TAG, "Event channel service destroyed")
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.danielealbano.androidremotecontrolmcp.channel.START"
        const val ACTION_STOP = "com.danielealbano.androidremotecontrolmcp.channel.STOP"
        const val ACTION_GEOFENCE_EVENT = "com.danielealbano.androidremotecontrolmcp.channel.GEOFENCE_EVENT"

        /** Re-reads the event sources and the foreground service type of a running channel; idempotent. */
        const val ACTION_REFRESH_SOURCES = "com.danielealbano.androidremotecontrolmcp.channel.REFRESH_SOURCES"

        /** True when the app's UI starts the channel, so the location type is allowed without background location. */
        const val EXTRA_FROM_UI = "from_ui"
        const val EXTRA_GEOFENCE_ZONE_ID = "geofence_zone_id"
        const val EXTRA_GEOFENCE_TRANSITION = "geofence_transition"

        private const val NOTIFICATION_ID = 2

        /** The notification category of the ongoing notification, registered by McpNotificationChannels. */
        internal const val NOTIFICATION_CHANNEL_ID = "event_channel_status"
        private const val TAG = "MCP:EventChannelService"
        private const val HEALTH_CHECK_INTERVAL_MS = 30_000L

        private val _serviceStatus =
            MutableStateFlow<ChannelConnectionStatus>(ChannelConnectionStatus.Idle)
        val serviceStatus: StateFlow<ChannelConnectionStatus> = _serviceStatus.asStateFlow()
    }
}

/**
 * The channel's foreground service type. With targetSdk 34 a `location` foreground service needs a location
 * permission, and background location when it is not started from the app's UI (the boot start); otherwise the
 * channel runs as `specialUse`.
 */
internal fun channelServiceType(
    fineLocation: Boolean,
    backgroundLocation: Boolean,
    fromUi: Boolean,
): Int =
    if (fineLocation && (fromUi || backgroundLocation)) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
    } else {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
    }

private fun Context.channelServiceTypeFor(fromUi: Boolean): Int =
    channelServiceType(
        PermissionUtils.isLocationPermissionGranted(this),
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED,
        fromUi,
    )

internal fun channelStartedLogMessage(endpointUrl: String): UiText = uiText(R.string.log_channel_started, endpointUrl)

internal val CHANNEL_STOPPED_LOG_MESSAGE = uiText(R.string.log_channel_stopped)

internal val CHANNEL_START_FAILED_LOG_MESSAGE = uiText(R.string.log_channel_start_failed_no_endpoint)
