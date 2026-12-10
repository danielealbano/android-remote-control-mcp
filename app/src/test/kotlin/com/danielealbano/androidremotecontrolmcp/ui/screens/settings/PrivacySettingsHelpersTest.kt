package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("PrivacySettings helpers")
class PrivacySettingsHelpersTest {
    @Test
    fun `a detection rate is a percentage of the user's language with one decimal`() {
        assertEquals("90,9%", formatDetectionRate(90.9, Locale.ITALY))
        assertEquals("100,0%", formatDetectionRate(100.0, Locale.ITALY))
        assertEquals("0.8%", formatDetectionRate(0.8, Locale.US))
    }

    @Test
    fun `an overhead estimate is a number of the user's language with one decimal`() {
        assertEquals("5,1", formatEstimate(5.1, Locale.ITALY))
        assertEquals("0,4", formatEstimate(0.4, Locale.CANADA_FRENCH))
        assertEquals("12.0", formatEstimate(12.0, Locale.US))
    }
}
