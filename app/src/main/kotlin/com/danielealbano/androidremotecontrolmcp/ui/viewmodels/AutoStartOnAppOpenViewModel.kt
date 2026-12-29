package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.mcp.McpListenerRules
import com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerService
import com.danielealbano.androidremotecontrolmcp.ui.MainScreens
import com.danielealbano.androidremotecontrolmcp.ui.components.mcpStartAllowed
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Auto-start on app open: each time the app comes to the foreground ([MainScreens.Start.APP_OPENED]), starts the
 * server when the setting is on and Start could ([mcpStartAllowed]). A screen recreated by a configuration change, or
 * one shown again from under another main screen, was not opened and starts nothing.
 */
@HiltViewModel
class AutoStartOnAppOpenViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val listenerRules: McpListenerRules,
        private val mainScreens: MainScreens,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        /** A main screen started: when that opened the app, starts the server, unless the app is gone again by then. */
        fun onScreenStarted(context: Context) {
            val start = mainScreens.onStarted()
            if (start == MainScreens.Start.RECREATED) {
                Logger.d(TAG, "Screen recreated for a configuration change: no auto-start on app open")
            }
            if (start != MainScreens.Start.APP_OPENED) return
            val appContext = context.applicationContext
            viewModelScope.launch {
                if (startsOnAppOpen(appContext) && mainScreens.anyStarted) {
                    Logger.i(TAG, "Auto-start on app open: starting the MCP server")
                    val intent = Intent(appContext, McpServerService::class.java)
                    intent.action = McpServerService.ACTION_START
                    appContext.startForegroundService(intent)
                }
            }
        }

        /** A main screen is no longer visible: [changingConfigurations] when it is recreated at once. */
        fun onScreenStopped(changingConfigurations: Boolean) = mainScreens.onStopped(changingConfigurations)

        private suspend fun startsOnAppOpen(context: Context): Boolean =
            withContext(ioDispatcher) {
                val config = settingsRepository.serverConfig.first()
                config.autoStartOnAppOpen &&
                    mcpStartAllowed(
                        McpServerService.serverStatus.value,
                        PermissionUtils.isAccessibilityServiceEnabled(context, McpAccessibilityService::class.java),
                        listenerRules.check(config).startProblem != null,
                    )
            }

        private companion object {
            const val TAG = "MCP:AutoStartOnAppOpen"
        }
    }
