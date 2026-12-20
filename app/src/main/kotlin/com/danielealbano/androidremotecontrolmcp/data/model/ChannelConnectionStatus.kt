package com.danielealbano.androidremotecontrolmcp.data.model

import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived

sealed class ChannelConnectionStatus {
    data object Idle : ChannelConnectionStatus()

    data object Active : ChannelConnectionStatus()

    /**
     * The endpoint failed: [message] in English, and [text] for the user, in their language when the error is the
     * app's own, else as received.
     */
    data class Error(
        val message: String,
        val text: UiText = textAsReceived(message),
    ) : ChannelConnectionStatus()
}
