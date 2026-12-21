package com.danielealbano.androidremotecontrolmcp.utils

import com.danielealbano.androidremotecontrolmcp.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("autoStopText")
class AutoStopTextTest {
    @Test
    fun `whole hours are hours, anything else minutes, and 0 is off`() {
        assertEquals(uiText(R.string.auto_stop_off), autoStopText(0))
        assertEquals(pluralText(R.plurals.auto_stop_minutes, 1, 1), autoStopText(1))
        assertEquals(pluralText(R.plurals.auto_stop_minutes, 45, 45), autoStopText(45))
        assertEquals(pluralText(R.plurals.auto_stop_hours, 1, 1), autoStopText(60))
        assertEquals(pluralText(R.plurals.auto_stop_minutes, 90, 90), autoStopText(90))
        assertEquals(pluralText(R.plurals.auto_stop_hours, 24, 24), autoStopText(1440))
        assertEquals(pluralText(R.plurals.auto_stop_hours, 48, 48), autoStopText(2880))
    }
}
