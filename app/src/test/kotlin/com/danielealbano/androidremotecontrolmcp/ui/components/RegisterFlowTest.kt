package com.danielealbano.androidremotecontrolmcp.ui.components

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelEndpoint
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RegisterFlow")
class RegisterFlowTest {
    private val target = RegisterTarget.CHATGPT
    private val tunnelOn = ServerConfig(tunnelEnabled = true, oauthEnabled = true)
    private val oauthOff = tunnelOn.copy(oauthEnabled = false)
    private val running =
        ServerStatus.Running(port = 8080, bindingAddress = "127.0.0.1", oauthEnabled = true, publicUrlOverride = "")
    private val url = "https://abc.d.arc-tunnel.io"
    private val connected = connected(TunnelProviderType.ARC_TUNNEL, TunnelEndpoint(url, valid = true))
    private val stopped = listOf(ServerStatus.Stopped, ServerStatus.Stopping, ServerStatus.Error("port in use"))

    private fun connected(
        provider: TunnelProviderType,
        vararg endpoints: TunnelEndpoint,
    ) = TunnelStatus.Connected(endpoints.toList(), provider)

    private fun tap(
        config: ServerConfig,
        tunnel: TunnelStatus,
        server: ServerStatus,
        accessibility: Boolean = true,
    ) = RegisterFlow.tap(target, RegisterSnapshot(config, tunnel, server), accessibility)

    private fun waiting(
        tunnel: TunnelStatus,
        server: ServerStatus,
        config: ServerConfig = tunnelOn,
        serverWasUp: Boolean = false,
    ) = RegisterFlow.waiting(target, RegisterSnapshot(config, tunnel, server), serverWasUp)

    private fun asking(
        enableOauth: Boolean,
        server: ServerAction,
    ) = RegisterFlowState.Asking(target, enableOauth, server)

    private val waitingState = RegisterFlowState.Waiting(target)

    @Test
    @DisplayName("a URL that can be registered opens at once, whatever the tunnel provider")
    fun readyOpensAtOnce() {
        listOf(TunnelProviderType.ARC_TUNNEL, TunnelProviderType.NGROK, TunnelProviderType.CLOUDFLARE).forEach {
            val tunnel = connected(it, TunnelEndpoint(url, valid = true))
            assertEquals(RegisterFlowState.Ready(target, "$url/mcp"), tap(tunnelOn, tunnel, running), it.name)
        }
    }

    @Test
    @DisplayName("a server not running (stopped, stopping or failed) is to start, with OAuth turned on when off")
    fun stoppedServerAsksToStart() {
        stopped.forEach {
            assertEquals(asking(false, ServerAction.START), tap(tunnelOn, connected, it), it.toString())
            assertEquals(asking(true, ServerAction.START), tap(oauthOff, TunnelStatus.Disconnected, it), it.toString())
        }
    }

    @Test
    @DisplayName("a running server started with other settings is to restart; OAuth alone is turned on without one")
    fun runningServerAsksToRestartOnlyWhenNeeded() {
        val overrideChanged = tunnelOn.copy(publicUrlOverride = "https://phone.example.org")
        assertEquals(asking(false, ServerAction.RESTART), tap(overrideChanged, connected, running))
        val startedWithoutOauth = running.copy(oauthEnabled = false)
        assertEquals(asking(false, ServerAction.RESTART), tap(tunnelOn, connected, startedWithoutOauth))
        assertEquals(asking(true, ServerAction.RESTART), tap(oauthOff, connected, startedWithoutOauth))
        // OAuth turned off after the start: turning it back on matches the running server again
        assertEquals(asking(true, ServerAction.NONE), tap(oauthOff, connected, running))
        val bothChanged = oauthOff.copy(publicUrlOverride = "https://phone.example.org")
        assertEquals(asking(true, ServerAction.RESTART), tap(bothChanged, connected, running))
    }

    @Test
    @DisplayName("a failed tunnel with something else to fix asks the fix first: OAuth, or a restart")
    fun failedTunnelAsksTheFixFirst() {
        val failed = TunnelStatus.Error("Failed to start ngrok: ERR_NGROK_334")
        assertEquals(asking(true, ServerAction.NONE), tap(oauthOff, failed, running))
        assertEquals(asking(false, ServerAction.RESTART), tap(tunnelOn, failed, running.copy(oauthEnabled = false)))
        val overrideChanged = tunnelOn.copy(publicUrlOverride = "https://phone.example.org")
        assertEquals(asking(false, ServerAction.RESTART), tap(overrideChanged, failed, running))
    }

    @Test
    @DisplayName("a starting server is waited for, or restarted to turn OAuth on (it read the settings already)")
    fun startingServer() {
        assertEquals(waitingState, tap(tunnelOn, TunnelStatus.Disconnected, ServerStatus.Starting))
        assertEquals(
            asking(true, ServerAction.RESTART),
            tap(oauthOff, TunnelStatus.Disconnected, ServerStatus.Starting),
        )
    }

    @Test
    @DisplayName("without the accessibility service a start or restart fails; waiting or OAuth alone still go on")
    fun accessibilityOff() {
        val off = RegisterFlowState.Failed(target, RegisterFailure.AccessibilityOff)
        stopped.forEach { assertEquals(off, tap(tunnelOn, connected, it, accessibility = false), it.toString()) }
        val overrideChanged = tunnelOn.copy(publicUrlOverride = "https://phone.example.org")
        assertEquals(off, tap(overrideChanged, connected, running, accessibility = false))
        assertEquals(off, tap(oauthOff, TunnelStatus.Disconnected, ServerStatus.Starting, accessibility = false))
        assertEquals(waitingState, tap(tunnelOn, TunnelStatus.Connecting, running, accessibility = false))
        assertEquals(asking(true, ServerAction.NONE), tap(oauthOff, connected, running, accessibility = false))
        assertEquals(
            RegisterFlowState.Ready(target, "$url/mcp"),
            tap(tunnelOn, connected, running, accessibility = false),
        )
    }

    @Test
    @DisplayName("a running server whose tunnel is coming up waits; a failed tunnel fails; no tunnel has no buttons")
    fun tunnelStates() {
        listOf(TunnelStatus.Disconnected, TunnelStatus.Connecting).forEach {
            assertEquals(waitingState, tap(tunnelOn, it, running), it.toString())
        }
        val failed = RegisterFlowState.Failed(target, RegisterFailure.TunnelFailed)
        val wrongRoute = connected(TunnelProviderType.CLOUDFLARE, TunnelEndpoint("https://x.example.org", false))
        assertEquals(failed, tap(tunnelOn, TunnelStatus.Error("cloudflared binary not found"), running))
        assertEquals(failed, tap(tunnelOn, wrongRoute, running))
        assertEquals(waitingState, tap(tunnelOn, connected(TunnelProviderType.CLOUDFLARE), running))
        assertEquals(null, tap(ServerConfig(), connected, running))
    }

    @Test
    @DisplayName("the wait goes on while the server stops, starts or restarts, and the tunnel comes up")
    fun waitGoesOn() {
        listOf(ServerStatus.Stopped, ServerStatus.Stopping, ServerStatus.Starting).forEach {
            assertEquals(waitingState, waiting(connected, it), it.toString())
        }
        listOf(TunnelStatus.Disconnected, TunnelStatus.Connecting).forEach {
            assertEquals(waitingState, waiting(it, running), it.toString())
        }
        // A server that came up with other settings than the saved ones (changed while it started), or a saved OAuth
        // not read yet
        assertEquals(waitingState, waiting(connected, running.copy(oauthEnabled = false)))
        assertEquals(waitingState, waiting(connected, running, oauthOff))
    }

    @Test
    @DisplayName("the wait ends with the URL of any provider, the override when set, or the failure")
    fun waitEnds() {
        listOf(TunnelProviderType.ARC_TUNNEL, TunnelProviderType.NGROK, TunnelProviderType.CLOUDFLARE).forEach {
            val tunnel = connected(it, TunnelEndpoint(url, valid = true))
            assertEquals(RegisterFlowState.Ready(target, "$url/mcp"), waiting(tunnel, running), it.name)
        }
        val override = tunnelOn.copy(publicUrlOverride = "https://phone.example.org")
        val withOverride = running.copy(publicUrlOverride = "https://phone.example.org")
        assertEquals(
            RegisterFlowState.Ready(target, "https://phone.example.org/mcp"),
            waiting(connected, withOverride, override),
        )
        assertEquals(
            RegisterFlowState.Failed(target, RegisterFailure.ServerFailed(textAsReceived("port in use"))),
            waiting(TunnelStatus.Disconnected, ServerStatus.Error("port in use")),
        )
        val unknown = uiText(R.string.server_error_unknown_start)
        assertEquals(
            RegisterFlowState.Failed(target, RegisterFailure.ServerFailed(unknown)),
            waiting(TunnelStatus.Disconnected, ServerStatus.Error("Unknown error starting server", unknown)),
        )
        val failed = RegisterFlowState.Failed(target, RegisterFailure.TunnelFailed)
        assertEquals(failed, waiting(TunnelStatus.Error("Failed to start ngrok: ERR_NGROK_334"), running))
    }

    @Test
    @DisplayName("a server stopped after it was up during the wait ends it with nothing to say; before, it waits")
    fun stoppedAfterUpEndsTheWait() {
        listOf(ServerStatus.Stopping, ServerStatus.Stopped).forEach {
            assertEquals(null, waiting(TunnelStatus.Disconnected, it, serverWasUp = true), it.toString())
            assertEquals(waitingState, waiting(TunnelStatus.Disconnected, it, serverWasUp = false), it.toString())
        }
        assertEquals(waitingState, waiting(TunnelStatus.Connecting, running, serverWasUp = true))
        assertEquals(
            RegisterFlowState.Failed(target, RegisterFailure.ServerFailed(textAsReceived("port in use"))),
            waiting(TunnelStatus.Disconnected, ServerStatus.Error("port in use"), serverWasUp = true),
        )
    }

    @Test
    @DisplayName("a Cloudflare token tunnel connected with no hostname waits for its configuration update")
    fun cloudflareTokenWaitsForItsHostname() {
        val registered = connected(TunnelProviderType.CLOUDFLARE)
        assertEquals(waitingState, waiting(registered, running))
        val routed = connected(TunnelProviderType.CLOUDFLARE, TunnelEndpoint("https://mcp.example.org", true))
        assertEquals(RegisterFlowState.Ready(target, "https://mcp.example.org/mcp"), waiting(routed, running))
        val wrongRoute = connected(TunnelProviderType.CLOUDFLARE, TunnelEndpoint("https://mcp.example.org", false))
        assertEquals(RegisterFlowState.Failed(target, RegisterFailure.TunnelFailed), waiting(wrongRoute, running))
    }

    @Test
    @DisplayName("the question and its yes button name what happens: OAuth, a start or a restart")
    fun questionAndConfirm() {
        val cases =
            listOf(
                asking(false, ServerAction.START) to (R.string.register_ask_start to R.string.register_action_start),
                asking(false, ServerAction.RESTART) to
                    (R.string.register_ask_restart to R.string.register_action_restart),
                asking(true, ServerAction.NONE) to (R.string.register_ask_oauth to R.string.register_action_oauth),
                asking(true, ServerAction.START) to
                    (R.string.register_ask_oauth_start to R.string.register_action_start),
                asking(true, ServerAction.RESTART) to
                    (R.string.register_ask_oauth_restart to R.string.register_action_restart),
            )
        cases.forEach { (asking, expected) ->
            assertEquals(expected.first, RegisterFlow.questionRes(asking), asking.toString())
            assertEquals(expected.second, RegisterFlow.confirmRes(asking), asking.toString())
        }
    }
}
