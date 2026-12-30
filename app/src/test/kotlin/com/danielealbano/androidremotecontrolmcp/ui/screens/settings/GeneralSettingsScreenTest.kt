package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.utils.pluralText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("GeneralSettingsScreen")
class GeneralSettingsScreenTest {
    @Test
    fun `network and a specific IP ask for the exposure warning, localhost does not`() {
        assertTrue(bindingNeedsExposureWarning(BindingAddress.NETWORK))
        assertTrue(bindingNeedsExposureWarning(BindingAddress.SPECIFIC))
        assertFalse(bindingNeedsExposureWarning(BindingAddress.LOCALHOST))
    }

    @Test
    fun `the auto-stop slider offers off, 5 to 45 minutes and every hour up to a day`() {
        assertEquals(listOf(0, 5, 15, 30, 45), AUTO_STOP_CHOICES.take(5))
        assertEquals((1..24).map { it * 60 }, AUTO_STOP_CHOICES.drop(5))
        AUTO_STOP_CHOICES.forEachIndexed { index, minutes ->
            assertEquals(index, choicePosition(AUTO_STOP_CHOICES, minutes))
        }
    }

    @Test
    fun `an auto-stop time only adb can set shows at the next longer choice, never at off`() {
        assertEquals(1, choicePosition(AUTO_STOP_CHOICES, 1))
        assertEquals(6, choicePosition(AUTO_STOP_CHOICES, 90))
        assertEquals(AUTO_STOP_CHOICES.lastIndex, choicePosition(AUTO_STOP_CHOICES, Int.MAX_VALUE))
    }

    @Test
    fun `screen awake slider offers exactly off and one to thirty minute choices`() {
        assertEquals(listOf(0, 60, 120, 300, 600, 900, 1800), SCREEN_AWAKE_CHOICES)
        assertTrue(SCREEN_AWAKE_CHOICES.all(ServerConfig::isValidScreenAwakeTimeout))
        SCREEN_AWAKE_CHOICES.forEachIndexed { index, seconds ->
            assertEquals(index, choicePosition(SCREEN_AWAKE_CHOICES, seconds))
        }
        assertEquals(2, choicePosition(SCREEN_AWAKE_CHOICES, 61))
    }

    @Test
    fun `the screen-awake time shows off, whole minutes as minutes and other seconds as seconds`() {
        assertEquals(uiText(R.string.auto_stop_off), screenAwakeText(0))
        assertEquals(pluralText(R.plurals.auto_stop_minutes, 2, 2), screenAwakeText(120))
        assertEquals(pluralText(R.plurals.auto_stop_minutes, 30, 30), screenAwakeText(1800))
        assertEquals(uiText(R.string.config_screen_awake_timeout_value_seconds, 90), screenAwakeText(90))
    }
}
