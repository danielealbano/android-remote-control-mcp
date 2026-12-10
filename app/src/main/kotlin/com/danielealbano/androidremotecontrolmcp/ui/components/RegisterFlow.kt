package com.danielealbano.androidremotecontrolmcp.ui.components

import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.utils.UiText

/** What the server needs before the services can log in: nothing, a start, or a restart with the saved settings. */
enum class ServerAction { NONE, START, RESTART }

/** Why a registration cannot go on. */
sealed interface RegisterFailure {
    /** The server must start, and it does not without the accessibility service. */
    data object AccessibilityOff : RegisterFailure

    /** The tunnel failed, or its hostnames do not reach this server. */
    data object TunnelFailed : RegisterFailure

    /** The server failed to start, [text] saying why to the user. */
    data class ServerFailed(
        val text: UiText,
    ) : RegisterFailure
}

/** The saved settings and the live statuses a "Register with" button decides on. */
data class RegisterSnapshot(
    val config: ServerConfig,
    val tunnelStatus: TunnelStatus,
    val serverStatus: ServerStatus,
)

/** Where a tap on [target]'s "Register with" button stands. */
sealed interface RegisterFlowState {
    val target: RegisterTarget

    /** Asks to turn OAuth on ([enableOauth]) and to start or restart the server ([server]) first. */
    data class Asking(
        override val target: RegisterTarget,
        val enableOauth: Boolean,
        val server: ServerAction,
    ) : RegisterFlowState

    /** Waits for the public URL. */
    data class Waiting(
        override val target: RegisterTarget,
    ) : RegisterFlowState

    /** Cannot go on: [failure]. */
    data class Failed(
        override val target: RegisterTarget,
        val failure: RegisterFailure,
    ) : RegisterFlowState

    /** The URL is known: [target]'s page opens with [mcpUrl]. */
    data class Ready(
        override val target: RegisterTarget,
        val mcpUrl: String,
    ) : RegisterFlowState
}

/** The steps of the "Register with" buttons: what a tap leads to, and when the wait for the URL ends. */
object RegisterFlow {
    /**
     * A tap on [target] with [snapshot]: [RegisterFlowState.Ready] when the URL can be registered now, else a
     * question when OAuth is off or the server must start or restart (a failure when a start is needed and
     * [accessibilityEnabled] is false), else the wait or its end. Null without a tunnel (the card has no buttons).
     */
    fun tap(
        target: RegisterTarget,
        snapshot: RegisterSnapshot,
        accessibilityEnabled: Boolean,
    ): RegisterFlowState? {
        if (!snapshot.config.tunnelEnabled) return null
        val now = waiting(target, snapshot)
        val enableOauth = !snapshot.config.oauthEnabled
        val server = serverAction(snapshot, enableOauth)
        return when {
            now is RegisterFlowState.Ready -> {
                now
            }

            server != ServerAction.NONE && !accessibilityEnabled -> {
                RegisterFlowState.Failed(target, RegisterFailure.AccessibilityOff)
            }

            enableOauth || server != ServerAction.NONE -> {
                RegisterFlowState.Asking(target, enableOauth, server)
            }

            else -> {
                now
            }
        }
    }

    /**
     * The wait for [target]'s URL with [snapshot]: [RegisterFlowState.Ready] once it can be registered, failed when
     * the server fails or the tunnel has no working URL, null (the wait ends, nothing to say) when the server stopped
     * after it was up (at the tap, or starting or running during the wait; [serverWasUp]: someone stopped it), else
     * still waiting. A tunnel connected with no hostname yet keeps waiting: a Cloudflare token tunnel gets its
     * hostnames in a later configuration update.
     */
    fun waiting(
        target: RegisterTarget,
        snapshot: RegisterSnapshot,
        serverWasUp: Boolean = false,
    ): RegisterFlowState? {
        val state = RegisterLinks.cardState(snapshot.config, snapshot.tunnelStatus, snapshot.serverStatus)
        val enabled = state as? RegisterCardState.TunnelEnabled
        val mcpUrl = enabled?.mcpUrl
        val server = snapshot.serverStatus
        val tunnel = snapshot.tunnelStatus
        val noHostnameYet = tunnel is TunnelStatus.Connected && tunnel.endpoints.isEmpty()
        return when {
            mcpUrl != null && enabled.canRegister -> {
                RegisterFlowState.Ready(target, mcpUrl)
            }

            server is ServerStatus.Error -> {
                RegisterFlowState.Failed(target, RegisterFailure.ServerFailed(server.text))
            }

            enabled?.url == TunnelUrl.Missing.TUNNEL_FAILED && !noHostnameYet -> {
                RegisterFlowState.Failed(target, RegisterFailure.TunnelFailed)
            }

            enabled?.url == TunnelUrl.Missing.SERVER_STOPPED && serverWasUp -> {
                null
            }

            else -> {
                RegisterFlowState.Waiting(target)
            }
        }
    }

    /** The question of [asking]. */
    @StringRes
    fun questionRes(asking: RegisterFlowState.Asking): Int =
        when (asking.server) {
            ServerAction.START -> {
                if (asking.enableOauth) R.string.register_ask_oauth_start else R.string.register_ask_start
            }

            ServerAction.RESTART -> {
                if (asking.enableOauth) R.string.register_ask_oauth_restart else R.string.register_ask_restart
            }

            ServerAction.NONE -> {
                R.string.register_ask_oauth
            }
        }

    /** The label of [asking]'s yes button. */
    @StringRes
    fun confirmRes(asking: RegisterFlowState.Asking): Int =
        when (asking.server) {
            ServerAction.START -> R.string.register_action_start
            ServerAction.RESTART -> R.string.register_action_restart
            ServerAction.NONE -> R.string.register_action_oauth
        }

    /**
     * What the server needs: a start when it is not running (a failed one is started again), a restart when it runs
     * with other settings than the saved ones once OAuth is on, else nothing. A starting server has read the settings
     * already, so turning OAuth on needs a restart; another change of the Access settings while it starts is not seen.
     */
    private fun serverAction(
        snapshot: RegisterSnapshot,
        enableOauth: Boolean,
    ): ServerAction =
        when (val server = snapshot.serverStatus) {
            is ServerStatus.Running -> {
                val withOauth = snapshot.config.copy(oauthEnabled = true)
                val after = RegisterLinks.cardState(withOauth, snapshot.tunnelStatus, server)
                if ((after as? RegisterCardState.TunnelEnabled)?.restartNeeded == true) {
                    ServerAction.RESTART
                } else {
                    ServerAction.NONE
                }
            }

            ServerStatus.Starting -> {
                if (enableOauth) ServerAction.RESTART else ServerAction.NONE
            }

            ServerStatus.Stopped, ServerStatus.Stopping, is ServerStatus.Error -> {
                ServerAction.START
            }
        }
}
