package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.utils.autoStopText
import kotlin.math.roundToInt

internal val SCREEN_AWAKE_CHOICES = listOf(0, 60, 120, 300, 600, 900, ServerConfig.MAX_SCREEN_AWAKE_TIMEOUT_SECONDS)
private const val SECONDS_PER_MINUTE = 60

/** A valid ADB-only value appears at the next longer slider position, with its exact duration still displayed. */
internal fun screenAwakePosition(seconds: Int): Int =
    SCREEN_AWAKE_CHOICES.indexOfFirst { it >= seconds }.takeIf { it >= 0 } ?: SCREEN_AWAKE_CHOICES.lastIndex

@Suppress("FunctionNaming")
@Composable
internal fun ScreenAwakeSlider(
    seconds: Int,
    onSecondsChanged: (Int) -> Unit,
    enabled: Boolean,
) {
    var pending by remember(seconds) { mutableStateOf<Int?>(null) }
    val label = stringResource(R.string.config_screen_awake_timeout_label)
    val current = pending ?: seconds
    val value =
        if (current % SECONDS_PER_MINUTE == 0) {
            autoStopText(current / SECONDS_PER_MINUTE).resolve()
        } else {
            stringResource(R.string.config_tool_call_indicator_wait_value, current)
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
    Slider(
        value = screenAwakePosition(current).toFloat(),
        onValueChange = { pending = SCREEN_AWAKE_CHOICES[it.roundToInt()] },
        onValueChangeFinished = {
            val selected = pending
            pending = null
            if (enabled && selected != null && selected != seconds) onSecondsChanged(selected)
        },
        enabled = enabled,
        valueRange = 0f..SCREEN_AWAKE_CHOICES.lastIndex.toFloat(),
        steps = SCREEN_AWAKE_CHOICES.size - 2,
        modifier =
            Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = value
            },
    )
    Text(
        text = stringResource(R.string.config_screen_awake_timeout_description),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
