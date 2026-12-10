package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerService
import com.danielealbano.androidremotecontrolmcp.services.mcp.McpServerStarter
import com.danielealbano.androidremotecontrolmcp.services.tunnel.TunnelManager
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterFailure
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterFlow
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterFlowState
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterSnapshot
import com.danielealbano.androidremotecontrolmcp.ui.components.RegisterTarget
import com.danielealbano.androidremotecontrolmcp.ui.components.ServerAction
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the "Register with" buttons ([RegisterFlow]): a tap opens the service's page when the URL can be registered,
 * else asks to turn OAuth on and to start or restart the server, waits for the URL, and then opens the page. The
 * server work runs through [McpServerStarter], so it finishes even if this is cleared meanwhile.
 */
@HiltViewModel
class RegisterViewModel
    @Inject
    constructor(
        settingsRepository: SettingsRepository,
        tunnelManager: TunnelManager,
        private val serverStarter: McpServerStarter,
        @param:ApplicationContext private val appContext: Context,
    ) : ViewModel() {
        private val snapshot: StateFlow<RegisterSnapshot?> =
            combine(
                settingsRepository.serverConfig,
                tunnelManager.tunnelStatus,
                McpServerService.serverStatus,
                ::RegisterSnapshot,
            ).stateIn(viewModelScope, SharingStarted.Eagerly, null)

        private val _flow = MutableStateFlow<RegisterFlowState?>(null)

        /** The flow under way: a question, the wait, a failure, or [RegisterFlowState.Ready] for the screen to open. */
        val flow: StateFlow<RegisterFlowState?> = _flow.asStateFlow()

        private var waitJob: Job? = null

        /** A tap on [target]'s button; ignored while a flow is under way, and before the settings are read. */
        fun register(target: RegisterTarget) {
            val now = snapshot.value
            if (_flow.value != null || now == null) return
            val accessibility =
                PermissionUtils.isAccessibilityServiceEnabled(appContext, McpAccessibilityService::class.java)
            val state = RegisterFlow.tap(target, now, accessibility)
            _flow.value = state
            if (state is RegisterFlowState.Waiting) waitForUrl(target, startsServer = false) {}
        }

        /** Yes to the question: turns OAuth on and starts or restarts the server as asked, then waits for the URL. */
        fun confirm() {
            val asking = _flow.value as? RegisterFlowState.Asking ?: return
            _flow.value = RegisterFlowState.Waiting(asking.target)
            val startsServer = asking.server != ServerAction.NONE
            waitForUrl(asking.target, startsServer) { serverStarter.prepare(asking.enableOauth, startsServer) }
        }

        /** Ends the flow: Cancel or Close, or the page opened. What the server was asked to do goes on. */
        fun close() {
            _flow.value = null
            waitJob?.cancel()
            waitJob = null
        }

        /**
         * Runs [prepare], then waits until [RegisterFlow.waiting] says the URL is ready or why it is not. A server that
         * was up and stopped (stopped by someone) ends the flow: up at the tap when the wait starts no server
         * ([startsServer] false), else once it came up after the start.
         */
        private fun waitForUrl(
            target: RegisterTarget,
            startsServer: Boolean,
            prepare: suspend () -> Unit,
        ) {
            waitJob =
                viewModelScope.launch {
                    // Only after prepare: until then the server and the tunnel are still the old ones
                    val refused = startRefusal(prepare)
                    _flow.value =
                        if (refused != null) {
                            RegisterFlowState.Failed(target, RegisterFailure.ServerFailed(textAsReceived(refused)))
                        } else {
                            var serverWasUp = !startsServer
                            snapshot
                                .filterNotNull()
                                .map {
                                    val status = it.serverStatus
                                    serverWasUp = serverWasUp || status is ServerStatus.Starting ||
                                        status is ServerStatus.Running
                                    RegisterFlow.waiting(target, it, serverWasUp)
                                }.first { it !is RegisterFlowState.Waiting }
                        }
                }
        }

        /** Runs [prepare]; the reason when Android refuses to start the server, else null. */
        private suspend fun startRefusal(prepare: suspend () -> Unit): String? =
            try {
                prepare()
                null
            } catch (e: IllegalStateException) {
                // A cancellation is an IllegalStateException too: Cancel ends the wait, it is no failure
                if (e is CancellationException) throw e
                e.message ?: e.javaClass.simpleName
            }
    }
