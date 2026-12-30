@file:Suppress("TooManyFunctions")

package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.CertificateSource
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelConnectionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.StorageLocation
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.data.model.toSettingErrorText
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.mcp.ListenerSettingsCheck
import com.danielealbano.androidremotecontrolmcp.mcp.McpListenerRules
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.OAuthApprovalCoordinator
import com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService
import com.danielealbano.androidremotecontrolmcp.services.channel.EventChannelService
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerService
import com.danielealbano.androidremotecontrolmcp.services.notifications.McpNotificationListenerService
import com.danielealbano.androidremotecontrolmcp.services.power.BatteryOptimizationManager
import com.danielealbano.androidremotecontrolmcp.services.storage.StorageLocationProvider
import com.danielealbano.androidremotecontrolmcp.services.tunnel.TunnelManager
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CalendarPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val tunnelManager: TunnelManager,
        private val storageLocationProvider: StorageLocationProvider,
        private val batteryOptimizationManager: BatteryOptimizationManager,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val approvalCoordinator: OAuthApprovalCoordinator,
        private val listenerRules: McpListenerRules,
    ) : ViewModel() {
        private val _serverConfig = MutableStateFlow(ServerConfig())
        val serverConfig: StateFlow<ServerConfig> = _serverConfig.asStateFlow()

        private val _serverStatus = MutableStateFlow<ServerStatus>(ServerStatus.Stopped)
        val serverStatus: StateFlow<ServerStatus> = _serverStatus.asStateFlow()

        private val _portInput = MutableStateFlow("")
        val portInput: StateFlow<String> = _portInput.asStateFlow()

        private val _portError = MutableStateFlow<UiText?>(null)
        val portError: StateFlow<UiText?> = _portError.asStateFlow()

        private val _specificBindAddressInput = MutableStateFlow("")
        val specificBindAddressInput: StateFlow<String> = _specificBindAddressInput.asStateFlow()

        private val _tunnelLocalPortInput = MutableStateFlow("")
        val tunnelLocalPortInput: StateFlow<String> = _tunnelLocalPortInput.asStateFlow()

        private val _tunnelLocalPortError = MutableStateFlow<UiText?>(null)
        val tunnelLocalPortError: StateFlow<UiText?> = _tunnelLocalPortError.asStateFlow()

        private val _listenerCheck = MutableStateFlow(ListenerSettingsCheck())

        // Bumped to check again the same config against the device's addresses, which change
        private val listenerCheckRefresh = MutableStateFlow(0)

        /** What keeps the listener settings from starting the server (see [McpListenerRules.check]). */
        val listenerCheck: StateFlow<ListenerSettingsCheck> = _listenerCheck.asStateFlow()

        private val _hostnameInput = MutableStateFlow("")
        val hostnameInput: StateFlow<String> = _hostnameInput.asStateFlow()

        private val _hostnameError = MutableStateFlow<UiText?>(null)
        val hostnameError: StateFlow<UiText?> = _hostnameError.asStateFlow()

        private val _isAccessibilityEnabled = MutableStateFlow(false)
        val isAccessibilityEnabled: StateFlow<Boolean> = _isAccessibilityEnabled.asStateFlow()

        private val _isNotificationPermissionGranted = MutableStateFlow(false)
        val isNotificationPermissionGranted: StateFlow<Boolean> = _isNotificationPermissionGranted.asStateFlow()

        private val _isCameraPermissionGranted = MutableStateFlow(false)
        val isCameraPermissionGranted: StateFlow<Boolean> = _isCameraPermissionGranted.asStateFlow()

        private val _isMicrophonePermissionGranted = MutableStateFlow(false)
        val isMicrophonePermissionGranted: StateFlow<Boolean> = _isMicrophonePermissionGranted.asStateFlow()

        private val _isLocationPermissionGranted = MutableStateFlow(false)
        val isLocationPermissionGranted: StateFlow<Boolean> = _isLocationPermissionGranted.asStateFlow()

        private val _isContactsPermissionGranted = MutableStateFlow(false)
        val isContactsPermissionGranted: StateFlow<Boolean> = _isContactsPermissionGranted.asStateFlow()

        private val _isCallsPermissionGranted = MutableStateFlow(false)
        val isCallsPermissionGranted: StateFlow<Boolean> = _isCallsPermissionGranted.asStateFlow()

        private val _isCallingSupported = MutableStateFlow(false)
        val isCallingSupported: StateFlow<Boolean> = _isCallingSupported.asStateFlow()

        private val _isSmsPermissionGranted = MutableStateFlow(false)
        val isSmsPermissionGranted: StateFlow<Boolean> = _isSmsPermissionGranted.asStateFlow()
        private val _isMessagingSupported = MutableStateFlow(false)
        val isMessagingSupported: StateFlow<Boolean> = _isMessagingSupported.asStateFlow()

        private val _isCalendarPermissionGranted = MutableStateFlow(false)
        val isCalendarPermissionGranted: StateFlow<Boolean> = _isCalendarPermissionGranted.asStateFlow()

        private val _appListPermissionStatus = MutableStateFlow<AppListPermissions.Status?>(null)
        val appListPermissionStatus = _appListPermissionStatus.asStateFlow()

        private val _isBatteryOptimizationIgnored = MutableStateFlow(false)
        val isBatteryOptimizationIgnored: StateFlow<Boolean> = _isBatteryOptimizationIgnored.asStateFlow()

        private val _isNotificationListenerEnabled = MutableStateFlow(false)
        val isNotificationListenerEnabled: StateFlow<Boolean> = _isNotificationListenerEnabled.asStateFlow()

        private val _tunnelStatus = MutableStateFlow<TunnelStatus>(TunnelStatus.Disconnected)
        val tunnelStatus: StateFlow<TunnelStatus> = _tunnelStatus.asStateFlow()

        private val _ngrokAuthtokenInput = MutableStateFlow("")
        val ngrokAuthtokenInput: StateFlow<String> = _ngrokAuthtokenInput.asStateFlow()

        private val _ngrokDomainInput = MutableStateFlow("")
        val ngrokDomainInput: StateFlow<String> = _ngrokDomainInput.asStateFlow()

        private val _cloudflareTokenInput = MutableStateFlow("")
        val cloudflareTokenInput: StateFlow<String> = _cloudflareTokenInput.asStateFlow()

        private val _cloudflareExtraArgsInput = MutableStateFlow("")
        val cloudflareExtraArgsInput: StateFlow<String> = _cloudflareExtraArgsInput.asStateFlow()

        private val _cloudflareRunArgsInput = MutableStateFlow("")
        val cloudflareRunArgsInput: StateFlow<String> = _cloudflareRunArgsInput.asStateFlow()

        private val _storageLocations = MutableStateFlow<List<StorageLocation>>(emptyList())
        val storageLocations: StateFlow<List<StorageLocation>> = _storageLocations.asStateFlow()

        private val _fileSizeLimitInput = MutableStateFlow("")
        val fileSizeLimitInput: StateFlow<String> = _fileSizeLimitInput.asStateFlow()

        private val _fileSizeLimitError = MutableStateFlow<UiText?>(null)
        val fileSizeLimitError: StateFlow<UiText?> = _fileSizeLimitError.asStateFlow()

        private val _downloadTimeoutInput = MutableStateFlow("")
        val downloadTimeoutInput: StateFlow<String> = _downloadTimeoutInput.asStateFlow()

        private val _downloadTimeoutError = MutableStateFlow<UiText?>(null)
        val downloadTimeoutError: StateFlow<UiText?> = _downloadTimeoutError.asStateFlow()

        private val _screenAwakeTimeoutInput = MutableStateFlow("")
        val screenAwakeTimeoutInput: StateFlow<String> = _screenAwakeTimeoutInput.asStateFlow()

        private val _screenAwakeTimeoutError = MutableStateFlow<UiText?>(null)
        val screenAwakeTimeoutError: StateFlow<UiText?> = _screenAwakeTimeoutError.asStateFlow()

        private val _deviceSlugInput = MutableStateFlow("")
        val deviceSlugInput: StateFlow<String> = _deviceSlugInput.asStateFlow()

        private val _deviceSlugError = MutableStateFlow<UiText?>(null)
        val deviceSlugError: StateFlow<UiText?> = _deviceSlugError.asStateFlow()

        private val _storageError = MutableSharedFlow<UiText>(extraBufferCapacity = 1)
        val storageError: SharedFlow<UiText> = _storageError.asSharedFlow()

        init {
            // Apply the one-time auth-model migration before the UI reflects auth defaults.
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.ensureAuthModelMigrated()
            }
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.serverConfig.collect { config ->
                    _serverConfig.value = config
                    // Always sync text input fields from the authoritative config so that
                    // external changes (e.g. ADB broadcast) are reflected in the UI.
                    // StateFlow deduplicates equal values, so user-initiated saves that
                    // round-trip through DataStore do not cause extra recompositions.
                    _portInput.value = config.port.toString()
                    _portError.value = null
                    _specificBindAddressInput.value = config.specificBindAddress
                    _tunnelLocalPortInput.value = config.tunnelLocalPort.toString()
                    _tunnelLocalPortError.value = null
                    _hostnameInput.value = config.certificateHostname
                    _hostnameError.value = null
                    _ngrokAuthtokenInput.value = config.ngrokAuthtoken
                    _ngrokDomainInput.value = config.ngrokDomain
                    _cloudflareTokenInput.value = config.cloudflareTunnelToken
                    _cloudflareExtraArgsInput.value = config.cloudflareTunnelExtraArgs
                    _cloudflareRunArgsInput.value = config.cloudflareTunnelRunArgs
                    _fileSizeLimitInput.value = config.fileSizeLimitMb.toString()
                    _fileSizeLimitError.value = null
                    _downloadTimeoutInput.value = config.downloadTimeoutSeconds.toString()
                    _downloadTimeoutError.value = null
                    _screenAwakeTimeoutInput.value = config.screenAwakeTimeoutSeconds.toString()
                    _screenAwakeTimeoutError.value = null
                    _deviceSlugInput.value = config.deviceSlug
                    _deviceSlugError.value = null
                }
            }

            // The only writer of the listener check, so a check of an older config never replaces a newer one
            viewModelScope.launch(ioDispatcher) {
                combine(_serverConfig, listenerCheckRefresh) { config, _ -> config }
                    .collect { config -> _listenerCheck.value = listenerRules.check(config) }
            }

            // Collect server status from McpServerService's companion-level StateFlow.
            // This replaces the deprecated LocalBroadcastManager approach with a
            // Kotlin-idiomatic StateFlow collection pattern.
            viewModelScope.launch {
                McpServerService.serverStatus.collect { status ->
                    _serverStatus.value = status
                }
            }

            viewModelScope.launch {
                tunnelManager.tunnelStatus.collect { status ->
                    _tunnelStatus.value = status
                }
            }
        }

        fun updateScreenAwakeTimeout(input: String) {
            _screenAwakeTimeoutInput.value = input
            val seconds = input.toIntOrNull()
            val result = seconds?.let(settingsRepository::validateScreenAwakeTimeout)
            _screenAwakeTimeoutError.value =
                if (result == null) {
                    UiText(R.string.validation_screen_awake_timeout_not_a_number)
                } else {
                    result.exceptionOrNull()?.toSettingErrorText()
                }
            if (seconds != null && result?.isSuccess == true) {
                viewModelScope.launch(ioDispatcher) {
                    settingsRepository.updateScreenAwakeTimeout(seconds)
                }
            }
        }

        @Suppress("ReturnCount")
        fun updatePort(portString: String) {
            _portInput.value = portString

            if (portString.isBlank()) {
                _portError.value = UiText(R.string.port_error_required)
                return
            }

            val port = portString.toIntOrNull()
            if (port == null) {
                _portError.value = UiText(R.string.port_error_not_a_number)
                return
            }

            if (port < ServerConfig.MIN_PORT || port > ServerConfig.MAX_PORT) {
                _portError.value =
                    UiText(R.string.port_error_out_of_range, listOf(ServerConfig.MIN_PORT, ServerConfig.MAX_PORT))
                return
            }

            _portError.value = null
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updatePort(port)
            }
        }

        fun updateBindingAddress(address: BindingAddress) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateBindingAddress(address)
            }
        }

        /** Saves the Specific IP address as typed: [listenerCheck] reports what is wrong with it. */
        fun updateSpecificBindAddress(address: String) {
            _specificBindAddressInput.value = address
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateSpecificBindAddress(address)
            }
        }

        /** Saves the tunnel local port when it is valid, reporting the problem otherwise. */
        fun updateTunnelLocalPort(portString: String) {
            _tunnelLocalPortInput.value = portString
            val port = portString.toIntOrNull()
            val error =
                when {
                    portString.isBlank() -> UiText(R.string.port_error_required)
                    port == null -> UiText(R.string.port_error_not_a_number)
                    else -> settingsRepository.validatePort(port).exceptionOrNull()?.toSettingErrorText()
                }
            _tunnelLocalPortError.value = error
            if (error == null && port != null) {
                viewModelScope.launch(ioDispatcher) {
                    settingsRepository.updateTunnelLocalPort(port)
                }
            }
        }

        /** Checks the listener settings again, against the addresses the device has now (they change). */
        fun refreshListenerCheck() {
            listenerCheckRefresh.update { it + 1 }
        }

        fun updateAutoStartOnBoot(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateAutoStartOnBoot(enabled)
            }
        }

        fun updateAutoStartOnAppOpen(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateAutoStartOnAppOpen(enabled)
            }
        }

        fun updateAutoStopAfterInactivityMinutes(minutes: Int) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateAutoStopAfterInactivityMinutes(minutes)
            }
        }

        fun updateHideFromRecents(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateHideFromRecents(enabled)
            }
        }

        fun updateToolCallIndicatorEnabled(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateToolCallIndicatorEnabled(enabled)
            }
        }

        fun updateToolCallIndicatorWaitSeconds(seconds: Int) {
            if (settingsRepository.validateToolCallIndicatorWaitSeconds(seconds).isSuccess) {
                viewModelScope.launch(ioDispatcher) {
                    settingsRepository.updateToolCallIndicatorWaitSeconds(seconds)
                }
            }
        }

        fun updateHttpsEnabled(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateHttpsEnabled(enabled)
            }
        }

        fun updateCertificateSource(source: CertificateSource) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateCertificateSource(source)
            }
        }

        fun updateCertificateHostname(hostname: String) {
            _hostnameInput.value = hostname

            val result = settingsRepository.validateCertificateHostname(hostname)
            if (result.isFailure) {
                _hostnameError.value = result.exceptionOrNull()?.toSettingErrorText()
                return
            }

            _hostnameError.value = null
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateCertificateHostname(hostname)
            }
        }

        fun startServer(context: Context) {
            Logger.i(TAG, "Starting MCP server via McpServerService")
            // No optimistic Starting: the status shown is always the service's. After a failed start, a retry that
            // fails again publishes the same Error, which a StateFlow does not deliver twice, so a Starting set here
            // would be shown for good (a second tap meanwhile is ignored by the service)
            val intent =
                Intent(context, McpServerService::class.java).apply {
                    action = McpServerService.ACTION_START
                }
            context.startForegroundService(intent)
        }

        fun stopServer(context: Context) {
            Logger.i(TAG, "Stopping MCP server via McpServerService")
            _serverStatus.value = ServerStatus.Stopping
            val intent =
                Intent(context, McpServerService::class.java).apply {
                    action = McpServerService.ACTION_STOP
                }
            context.startForegroundService(intent)
        }

        fun refreshPermissionStatus(context: Context) {
            _isAccessibilityEnabled.value =
                PermissionUtils.isAccessibilityServiceEnabled(
                    context,
                    McpAccessibilityService::class.java,
                )
            _isNotificationPermissionGranted.value =
                PermissionUtils.isNotificationPermissionGranted(context)
            _isCameraPermissionGranted.value =
                PermissionUtils.isCameraPermissionGranted(context)
            _isMicrophonePermissionGranted.value =
                PermissionUtils.isMicrophonePermissionGranted(context)
            _isLocationPermissionGranted.value =
                PermissionUtils.isLocationPermissionGranted(context)
            _isContactsPermissionGranted.value =
                PermissionUtils.isContactsPermissionGranted(context)
            _isCallsPermissionGranted.value = CallsPermissions.isCallsPermissionGranted(context)
            _isCallingSupported.value = CallsPermissions.isCallingSupported(context)
            _isSmsPermissionGranted.value = SmsPermissions.isGranted(context)
            _isMessagingSupported.value = SmsPermissions.isMessagingSupported(context)
            _isCalendarPermissionGranted.value = CalendarPermissions.isCalendarPermissionGranted(context)
            _appListPermissionStatus.value = AppListPermissions.status(context)
            _isNotificationListenerEnabled.value =
                PermissionUtils.isNotificationListenerEnabled(
                    context,
                    McpNotificationListenerService::class.java,
                )
            _isBatteryOptimizationIgnored.value = batteryOptimizationManager.isIgnoringBatteryOptimizations()
            refreshStorageLocations()
            // A running channel re-reads its sources (a permission granted meanwhile); idempotent
            if (EventChannelService.serviceStatus.value != ChannelConnectionStatus.Idle) {
                val intent =
                    Intent(context, EventChannelService::class.java).apply {
                        action = EventChannelService.ACTION_REFRESH_SOURCES
                    }
                context.startService(intent)
            }
        }

        fun requestBatteryOptimizationExemption() {
            batteryOptimizationManager.requestExemption()
        }

        fun updateTunnelEnabled(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateTunnelEnabled(enabled)
            }
        }

        fun updateTunnelProvider(provider: TunnelProviderType) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateTunnelProvider(provider)
            }
        }

        fun updateNgrokAuthtoken(authtoken: String) {
            _ngrokAuthtokenInput.value = authtoken
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateNgrokAuthtoken(authtoken)
            }
        }

        fun updateNgrokDomain(domain: String) {
            _ngrokDomainInput.value = domain
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateNgrokDomain(domain)
            }
        }

        fun updateCloudflareTunnelMode(mode: CloudflareTunnelMode) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateCloudflareTunnelMode(mode)
            }
        }

        fun updateCloudflareTunnelToken(token: String) {
            _cloudflareTokenInput.value = token
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateCloudflareTunnelToken(token)
            }
        }

        fun updateCloudflareTunnelExtraArgs(extraArgs: String) {
            _cloudflareExtraArgsInput.value = extraArgs
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateCloudflareTunnelExtraArgs(extraArgs)
            }
        }

        fun updateCloudflareTunnelRunArgs(runArgs: String) {
            _cloudflareRunArgsInput.value = runArgs
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateCloudflareTunnelRunArgs(runArgs)
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun refreshStorageLocations() {
            viewModelScope.launch(ioDispatcher) {
                try {
                    _storageLocations.value = storageLocationProvider.getAllLocations()
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to refresh storage locations", e)
                }
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun addLocation(
            treeUri: Uri,
            description: String,
        ) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    storageLocationProvider.addLocation(treeUri, description)
                    refreshStorageLocations()
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to add storage location", e)
                    _storageError.tryEmit(UiText(R.string.storage_error_add, listOf("${e.message}")))
                }
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun removeLocation(locationId: String) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    storageLocationProvider.removeLocation(locationId)
                    refreshStorageLocations()
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to remove storage location $locationId", e)
                    _storageError.tryEmit(UiText(R.string.storage_error_remove, listOf("${e.message}")))
                }
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun updateLocationDescription(
            locationId: String,
            description: String,
        ) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    storageLocationProvider.updateLocationDescription(locationId, description)
                    refreshStorageLocations()
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to update description for $locationId", e)
                    _storageError.tryEmit(UiText(R.string.storage_error_update_description, listOf("${e.message}")))
                }
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun updateLocationAllowWrite(
            locationId: String,
            allowWrite: Boolean,
        ) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    storageLocationProvider.updateLocationAllowWrite(locationId, allowWrite)
                    _storageLocations.update { locations ->
                        locations.map { loc ->
                            if (loc.id == locationId) loc.copy(allowWrite = allowWrite) else loc
                        }
                    }
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to update allowWrite for $locationId", e)
                    refreshStorageLocations()
                    _storageError.tryEmit(UiText(R.string.storage_error_update_write, listOf("${e.message}")))
                }
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun updateLocationAllowDelete(
            locationId: String,
            allowDelete: Boolean,
        ) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    storageLocationProvider.updateLocationAllowDelete(locationId, allowDelete)
                    _storageLocations.update { locations ->
                        locations.map { loc ->
                            if (loc.id == locationId) loc.copy(allowDelete = allowDelete) else loc
                        }
                    }
                } catch (e: Exception) {
                    Logger.e(TAG, "Failed to update allowDelete for $locationId", e)
                    refreshStorageLocations()
                    _storageError.tryEmit(UiText(R.string.storage_error_update_delete, listOf("${e.message}")))
                }
            }
        }

        suspend fun isDuplicateTreeUri(treeUri: Uri): Boolean = storageLocationProvider.isDuplicateTreeUri(treeUri)

        @Suppress("ReturnCount")
        fun updateFileSizeLimit(limitString: String) {
            _fileSizeLimitInput.value = limitString

            if (limitString.isBlank()) {
                _fileSizeLimitError.value = UiText(R.string.storage_file_size_limit_required)
                return
            }

            val limit = limitString.toIntOrNull()
            if (limit == null) {
                _fileSizeLimitError.value = UiText(R.string.storage_error_not_a_number)
                return
            }

            val result = settingsRepository.validateFileSizeLimit(limit)
            if (result.isFailure) {
                _fileSizeLimitError.value = result.exceptionOrNull()?.toSettingErrorText()
                return
            }

            _fileSizeLimitError.value = null
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateFileSizeLimit(limit)
            }
        }

        @Suppress("ReturnCount")
        fun updateDownloadTimeout(timeoutString: String) {
            _downloadTimeoutInput.value = timeoutString

            if (timeoutString.isBlank()) {
                _downloadTimeoutError.value = UiText(R.string.storage_download_timeout_required)
                return
            }

            val timeout = timeoutString.toIntOrNull()
            if (timeout == null) {
                _downloadTimeoutError.value = UiText(R.string.storage_error_not_a_number)
                return
            }

            val result = settingsRepository.validateDownloadTimeout(timeout)
            if (result.isFailure) {
                _downloadTimeoutError.value = result.exceptionOrNull()?.toSettingErrorText()
                return
            }

            _downloadTimeoutError.value = null
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateDownloadTimeout(timeout)
            }
        }

        fun updateAllowHttpDownloads(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateAllowHttpDownloads(enabled)
            }
        }

        fun updateAllowUnverifiedHttpsCerts(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateAllowUnverifiedHttpsCerts(enabled)
            }
        }

        fun updateBlockLocalNetworkDownloads(enabled: Boolean) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateBlockLocalNetworkDownloads(enabled)
            }
        }

        fun updateDeviceSlug(slug: String) {
            _deviceSlugInput.value = slug

            val result = settingsRepository.validateDeviceSlug(slug)
            if (result.isFailure) {
                _deviceSlugError.value = result.exceptionOrNull()?.toSettingErrorText()
                return
            }

            _deviceSlugError.value = null
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateDeviceSlug(slug)
            }
        }

        fun shareText(
            context: Context,
            text: String,
        ) {
            val sendIntent =
                Intent().apply {
                    action = Intent.ACTION_SEND
                    putExtra(Intent.EXTRA_TEXT, text)
                    type = "text/plain"
                }
            val shareIntent = Intent.createChooser(sendIntent, null)
            shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(shareIntent)
        }

        val toolPermissionsConfig: StateFlow<ToolPermissionsConfig> =
            settingsRepository.serverConfig
                .map { it.toolPermissionsConfig }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(FLOW_TIMEOUT_MS), ToolPermissionsConfig())

        val hideFromRecents: StateFlow<Boolean> =
            settingsRepository.serverConfig
                .map { it.hideFromRecents }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(FLOW_TIMEOUT_MS), false)

        /**
         * True once the user dismissed the home-screen "Register with" card (persisted; enabling a tunnel clears it).
         * Starts true, so the card does not flash up before the saved value is read.
         */
        val registerCardDismissed: StateFlow<Boolean> =
            settingsRepository.registerCardDismissed
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(FLOW_TIMEOUT_MS), true)

        fun dismissRegisterCard() {
            viewModelScope.launch(ioDispatcher) { settingsRepository.updateRegisterCardDismissed(true) }
        }

        /**
         * True while the GitHub star card is due ([SettingsRepository.starPromptDue]). Starts false, so the card does
         * not flash up before the saved value is read.
         */
        val starCardDue: StateFlow<Boolean> =
            settingsRepository.starPromptDue
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(FLOW_TIMEOUT_MS), false)

        /** Hides the star card for good, whichever of its buttons was tapped. */
        fun answerStarCard() {
            viewModelScope.launch(ioDispatcher) { settingsRepository.answerStarPrompt() }
        }

        val pendingApprovalCount: StateFlow<Int> =
            approvalCoordinator
                .observePending()
                .map { it.size }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(FLOW_TIMEOUT_MS), 0)

        fun updateToolEnabled(
            toolName: String,
            enabled: Boolean,
        ) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateToolEnabled(toolName, enabled)
            }
        }

        fun updateParamEnabled(
            toolName: String,
            paramName: String,
            enabled: Boolean,
        ) {
            viewModelScope.launch(ioDispatcher) {
                settingsRepository.updateParamEnabled(toolName, paramName, enabled)
            }
        }

        companion object {
            private const val TAG = "MCP:MainViewModel"
            private const val FLOW_TIMEOUT_MS = 5_000L
        }
    }
