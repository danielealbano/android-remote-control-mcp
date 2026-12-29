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
 * Auto-start on app open: each time the main screen comes to the foreground, starts the server when the setting is on
 * and Start could ([mcpStartAllowed]). Kept across a configuration change (a rotation, a fold, a theme switch), so the
 * screen it recreates, which nobody opened, starts nothing.
 */
@HiltViewModel
class AutoStartOnAppOpenViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val listenerRules: McpListenerRules,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        // Whether the main screen is visible, and whether it stopped to be recreated at once; on the main thread
        private var screenStarted = false
        private var screenRecreated = false

        /** The main screen came to the foreground: a screen gone again once the settings are read starts nothing. */
        fun onScreenStarted(context: Context) {
            screenStarted = true
            if (screenRecreated) {
                screenRecreated = false
                Logger.d(TAG, "Screen recreated for a configuration change: no auto-start on app open")
                return
            }
            val appContext = context.applicationContext
            viewModelScope.launch {
                if (startsOnAppOpen(appContext) && screenStarted) {
                    Logger.i(TAG, "Auto-start on app open: starting the MCP server")
                    val intent = Intent(appContext, McpServerService::class.java)
                    intent.action = McpServerService.ACTION_START
                    appContext.startForegroundService(intent)
                }
            }
        }

        /** The main screen is no longer visible: [changingConfigurations] when it is recreated at once. */
        fun onScreenStopped(changingConfigurations: Boolean) {
            screenStarted = false
            screenRecreated = changingConfigurations
        }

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
