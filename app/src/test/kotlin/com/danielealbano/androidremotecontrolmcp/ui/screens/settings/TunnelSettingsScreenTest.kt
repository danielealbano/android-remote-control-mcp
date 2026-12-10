package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.mcp.ListenerSettingsCheck
import com.danielealbano.androidremotecontrolmcp.ui.components.UiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("TunnelSettingsScreen")
class TunnelSettingsScreenTest {
    private val conflict =
        ListenerSettingsCheck(
            tunnelPortError =
                SettingProblem(
                    SettingProblem.Reason.TUNNEL_PORT_NEEDS_OWN_LISTENER,
                    "choose another port",
                    listOf(8080),
                ),
        )

    @Test
    fun `the tunnel forwards to the tunnel local port, not the server port, in ASCII digits whatever the locale`() {
        val previous = java.util.Locale.getDefault()
        try {
            // A locale with native digits, which a %d format would use
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG"))

            assertEquals("http://localhost:61200", tunnelForwardUrl(ServerConfig(port = 8080, tunnelLocalPort = 61200)))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun `the tunnel port field shows the input's own error first`() {
        val notANumber = UiText(R.string.port_error_not_a_number)

        assertEquals(notANumber, tunnelLocalPortFieldError(notANumber, conflict))
    }

    @Test
    fun `without an input error the field shows the listener check's`() {
        assertEquals(
            UiText(R.string.tunnel_port_error_needs_own_listener, listOf(8080)),
            tunnelLocalPortFieldError(null, conflict),
        )
        assertNull(tunnelLocalPortFieldError(null, ListenerSettingsCheck()))
    }
}
