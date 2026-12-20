package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import com.danielealbano.androidremotecontrolmcp.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ChannelSettings helpers")
class ChannelSettingsHelpersTest {
    @Test
    fun `calls row state`() {
        // No calling wins over a missing permission
        assertEquals(
            CallsRowState(false, R.string.channel_calls_not_supported),
            callsRowState(callingSupported = false, permitted = false),
        )
        assertEquals(
            CallsRowState(false, R.string.channel_calls_not_supported),
            callsRowState(callingSupported = false, permitted = true),
        )
        assertEquals(
            CallsRowState(false, R.string.channel_calls_needs_permission),
            callsRowState(callingSupported = true, permitted = false),
        )
        assertEquals(CallsRowState(true, null), callsRowState(callingSupported = true, permitted = true))
    }
}
