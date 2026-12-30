package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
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
        AUTO_STOP_CHOICES.forEachIndexed { index, minutes -> assertEquals(index, autoStopPosition(minutes)) }
    }

    @Test
    fun `an auto-stop time only adb can set shows at the next longer choice, never at off`() {
        assertEquals(1, autoStopPosition(1))
        assertEquals(6, autoStopPosition(90))
        assertEquals(AUTO_STOP_CHOICES.lastIndex, autoStopPosition(Int.MAX_VALUE))
    }

    @Test
    fun `screen awake slider offers exactly off and one to thirty minute choices`() {
        assertEquals(listOf(0, 60, 120, 300, 600, 900, 1800), SCREEN_AWAKE_CHOICES)
        SCREEN_AWAKE_CHOICES.forEachIndexed { index, seconds -> assertEquals(index, screenAwakePosition(seconds)) }
        assertEquals(2, screenAwakePosition(61))
    }
}
