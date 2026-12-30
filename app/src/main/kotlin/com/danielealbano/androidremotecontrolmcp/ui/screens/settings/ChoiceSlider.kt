@file:Suppress("FunctionNaming")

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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The slider position for [value]: its own, or for a value only adb can set the next longer choice, so a setting
 * that is on never shows as off.
 */
internal fun choicePosition(
    choices: List<Int>,
    value: Int,
): Int = choices.indexOfFirst { it >= value }.takeIf { it >= 0 } ?: choices.lastIndex

/** A slider over the fixed [choices] of a setting, with its label, the text of its value and its description. */
@Composable
internal fun ChoiceSlider(
    label: String,
    description: String,
    choices: List<Int>,
    value: Int,
    valueText: @Composable (Int) -> String,
    onValueChosen: (Int) -> Unit,
    enabled: Boolean,
) {
    // The value adb set is shown as it is, and saved again only once the slider moves
    var pending by remember(value) { mutableStateOf<Int?>(null) }
    val shownText = valueText(pending ?: value)
    // The gap keeps a long translated label, which wraps, apart from the value
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(text = shownText, style = MaterialTheme.typography.bodyLarge)
    }
    Slider(
        value = choicePosition(choices, pending ?: value).toFloat(),
        onValueChange = { pending = choices[it.roundToInt()] },
        onValueChangeFinished = {
            val selected = pending
            pending = null
            if (enabled && selected != null && selected != value) onValueChosen(selected)
        },
        enabled = enabled,
        valueRange = 0f..choices.lastIndex.toFloat(),
        steps = choices.size - 2,
        modifier =
            Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = shownText
            },
    )
    Text(
        text = description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
