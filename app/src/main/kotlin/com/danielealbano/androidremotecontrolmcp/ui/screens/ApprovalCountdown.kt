package com.danielealbano.androidremotecontrolmcp.ui.screens

import java.util.Locale

/** [seconds] as minutes and seconds ("1:05") in the digits of [locale]. */
internal fun formatCountdown(
    seconds: Long,
    locale: Locale,
): String = String.format(locale, "%d:%02d", seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)

private const val SECONDS_PER_MINUTE = 60L
