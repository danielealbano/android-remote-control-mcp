package com.danielealbano.androidremotecontrolmcp.services.mcp

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.InvalidSettingException
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelEndpoint
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.data.model.toUiText
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.testutil.EnglishStrings
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.IOException

@DisplayName("serverStatusLogMessage / tunnelStatusLogMessage")
class ServerStatusLogMessageTest {
    @Test
    fun `messages for all five statuses`() {
        assertEquals("Server starting", serverStatusText(ServerStatus.Starting))
        assertEquals(
            "Server started on 127.0.0.1:8080",
            serverStatusText(
                ServerStatus.Running(
                    port = 8080,
                    bindingAddress = "127.0.0.1",
                    oauthEnabled = true,
                    publicUrlOverride = "",
                ),
            ),
        )
        assertEquals("Server stopping", serverStatusText(ServerStatus.Stopping))
        assertEquals("Server stopped", serverStatusText(ServerStatus.Stopped))
        assertEquals("Server error: boom", serverStatusText(ServerStatus.Error("boom")))
    }

    @Test
    fun `a failed start shows a setting's problem translated, another error as received, else the app's words`() {
        val problem =
            SettingProblem(
                SettingProblem.Reason.BIND_ADDRESS_NOT_ON_DEVICE,
                "10.0.0.9 is not an address",
                listOf("10.0.0.9"),
            )

        assertEquals(
            ServerStatus.Error("10.0.0.9 is not an address", problem.toUiText()),
            startFailureStatus(InvalidSettingException(problem)),
        )
        assertEquals(
            ServerStatus.Error("Address already in use", textAsReceived("Address already in use")),
            startFailureStatus(IOException("Address already in use")),
        )
        assertEquals(
            ServerStatus.Error("Unknown error starting server", uiText(R.string.server_error_unknown_start)),
            startFailureStatus(IllegalStateException()),
        )
        assertEquals("Server error: Unknown error starting server", serverStatusText(startFailureStatus(IOException())))
    }

    @Test
    fun `an IPv6 address is bracketed`() {
        assertEquals(
            "Server started on [2001:db8::20]:8080",
            serverStatusText(
                ServerStatus.Running(
                    port = 8080,
                    bindingAddress = "2001:db8::20",
                    oauthEnabled = true,
                    publicUrlOverride = "",
                ),
            ),
        )
    }

    @Test
    fun `tunnel messages for connecting connected error`() {
        assertEquals("Tunnel connecting…", tunnelStatusText(TunnelStatus.Connecting))
        assertEquals(
            "Tunnel connected: https://a.example.com, https://b.example.com",
            tunnelStatusText(
                TunnelStatus.Connected(
                    endpoints =
                        listOf(
                            TunnelEndpoint(url = "https://a.example.com", valid = true),
                            TunnelEndpoint(url = "https://b.example.com", valid = true),
                        ),
                    providerType = TunnelProviderType.CLOUDFLARE,
                ),
            ),
        )
        assertEquals("Tunnel error: nope", tunnelStatusText(TunnelStatus.Error("nope")))
    }

    @Test
    fun `tunnel disconnected produces no observer message`() {
        assertNull(tunnelStatusText(TunnelStatus.Disconnected))
    }

    @Test
    fun `privacy messages, with the app's own reasons and others as received`() {
        assertEquals("Privacy mode ready (model)", privacyStatusText(PrivacyModeStatus.Ready))
        assertEquals(
            "Privacy mode ready (deterministic only)",
            privacyStatusText(PrivacyModeStatus.ReadyDeterministicOnly),
        )
        assertEquals("Privacy mode disabled", privacyStatusText(PrivacyModeStatus.Disabled))
        assertEquals(
            "Privacy mode UNAVAILABLE: detection model not downloaded — data-returning tools are blocked",
            privacyStatusText(
                PrivacyModeStatus.Unavailable(
                    "detection model not downloaded",
                    uiText(R.string.privacy_reason_model_not_downloaded),
                ),
            ),
        )
        assertEquals(
            "Privacy mode UNAVAILABLE: HTTP 503 — data-returning tools are blocked",
            privacyStatusText(PrivacyModeStatus.Unavailable("HTTP 503")),
        )
    }
}

private fun privacyStatusText(status: PrivacyModeStatus): String {
    val message = privacyStatusLogMessage(status)
    return EnglishStrings.format(message)
}

private fun serverStatusText(status: ServerStatus): String = EnglishStrings.format(serverStatusLogMessage(status))

private fun tunnelStatusText(status: TunnelStatus): String? {
    val message = tunnelStatusLogMessage(status)
    return message?.let(EnglishStrings::format)
}
