@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.autoStopText
import com.danielealbano.androidremotecontrolmcp.utils.uiText

/** The screen-awake times the slider offers, in seconds: off, 1, 2, 5, 10, 15 and 30 minutes. */
internal val SCREEN_AWAKE_CHOICES = listOf(0, 60, 120, 300, 600, 900, ServerConfig.MAX_SCREEN_AWAKE_TIMEOUT_SECONDS)
private const val SECONDS_PER_MINUTE = 60

/** "Off", whole minutes as minutes, and a number of seconds only adb can set as seconds. */
internal fun screenAwakeText(seconds: Int): UiText =
    if (seconds % SECONDS_PER_MINUTE == 0) {
        autoStopText(seconds / SECONDS_PER_MINUTE)
    } else {
        uiText(R.string.config_screen_awake_timeout_value_seconds, seconds)
    }

@Composable
internal fun ScreenAwakeSlider(
    seconds: Int,
    onSecondsChanged: (Int) -> Unit,
    enabled: Boolean,
) {
    ChoiceSlider(
        label = stringResource(R.string.config_screen_awake_timeout_label),
        description = stringResource(R.string.config_screen_awake_timeout_description),
        choices = SCREEN_AWAKE_CHOICES,
        value = seconds,
        valueText = { screenAwakeText(it).resolve() },
        onValueChosen = onSecondsChanged,
        enabled = enabled,
    )
}
