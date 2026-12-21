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
            EventRowState(false, R.string.channel_calls_not_supported),
            callsRowState(callingSupported = false, permitted = false),
        )
        assertEquals(
            EventRowState(false, R.string.channel_calls_not_supported),
            callsRowState(callingSupported = false, permitted = true),
        )
        assertEquals(
            EventRowState(false, R.string.channel_calls_needs_permission),
            callsRowState(callingSupported = true, permitted = false),
        )
        assertEquals(EventRowState(true, null), callsRowState(callingSupported = true, permitted = true))
    }

    @Test
    fun `SMS row state`() {
        // No SMS messaging wins over a missing permission
        assertEquals(
            EventRowState(false, R.string.channel_sms_not_supported),
            smsRowState(messagingSupported = false, permitted = false),
        )
        assertEquals(
            EventRowState(false, R.string.channel_sms_not_supported),
            smsRowState(messagingSupported = false, permitted = true),
        )
        assertEquals(
            EventRowState(false, R.string.channel_sms_needs_permission),
            smsRowState(messagingSupported = true, permitted = false),
        )
        assertEquals(EventRowState(true, null), smsRowState(messagingSupported = true, permitted = true))
    }
}
