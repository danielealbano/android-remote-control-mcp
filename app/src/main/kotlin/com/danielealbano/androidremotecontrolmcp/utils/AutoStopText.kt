package com.danielealbano.androidremotecontrolmcp.utils

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig

private const val MINUTES_PER_HOUR = 60

/** The time without use after which the server stops: "Off", whole hours as hours, anything else as minutes. */
internal fun autoStopText(minutes: Int): UiText {
    val hours = minutes / MINUTES_PER_HOUR
    return when {
        minutes == ServerConfig.AUTO_STOP_OFF -> uiText(R.string.auto_stop_off)
        minutes % MINUTES_PER_HOUR == 0 -> pluralText(R.plurals.auto_stop_hours, hours, hours)
        else -> pluralText(R.plurals.auto_stop_minutes, minutes, minutes)
    }
}
