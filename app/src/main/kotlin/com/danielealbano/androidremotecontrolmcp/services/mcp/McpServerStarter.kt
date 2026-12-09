package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.content.Context
import android.content.Intent
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Brings the MCP server up with the saved settings, for a flow that then waits for it ("Register with" card). */
interface McpServerStarter {
    /**
     * Turns OAuth on when [enableOauth], then, when [start], starts the server: one running, starting or failed is
     * stopped first and started again once it reports stopped, so it serves the saved settings. The work runs in the
     * app's scope and finishes even if the caller is cancelled (a screen closed meanwhile); this returns when it is
     * done, and throws [IllegalStateException] when Android refuses to start the service (the app in the background).
     */
    suspend fun prepare(
        enableOauth: Boolean,
        start: Boolean,
    )
}

@Singleton
class McpServerStarterImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val settingsRepository: SettingsRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : McpServerStarter {
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        override suspend fun prepare(
            enableOauth: Boolean,
            start: Boolean,
        ) {
            // async: a failure reaches the caller's await, and is dropped (never a crash) when the caller is gone
            scope
                .async {
                    if (enableOauth) settingsRepository.updateOauthEnabled(true)
                    if (start) startFresh()
                }.await()
        }

        private suspend fun startFresh() {
            val status = McpServerService.serverStatus
            val current = status.value
            if (current !is ServerStatus.Stopped && current !is ServerStatus.Stopping) {
                Logger.i(TAG, "Stopping the MCP server to start it with the saved settings")
                send(McpServerService.ACTION_STOP)
            }
            status.first { it is ServerStatus.Stopped }
            Logger.i(TAG, "Starting the MCP server")
            send(McpServerService.ACTION_START)
        }

        private fun send(serviceAction: String) {
            val intent = Intent(context, McpServerService::class.java).apply { action = serviceAction }
            try {
                context.startForegroundService(intent)
            } catch (e: IllegalStateException) {
                // Logged here: when the caller is gone, the exception reaches no one
                Logger.w(TAG, "Android refused $serviceAction for the MCP server: ${e.message}")
                throw e
            }
        }

        private companion object {
            const val TAG = "MCP:ServerStarter"
        }
    }
