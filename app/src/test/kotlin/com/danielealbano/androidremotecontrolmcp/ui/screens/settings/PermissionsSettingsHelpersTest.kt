package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("PermissionsSettings helpers")
class PermissionsSettingsHelpersTest {
    @Test
    fun `the button goes below the text only when the text beside it would break its longest word`() {
        assertFalse(isPermissionButtonBelowText(besideWidth = 300, longestWordWidth = 180))
        assertFalse(isPermissionButtonBelowText(besideWidth = 180, longestWordWidth = 180))
        assertTrue(isPermissionButtonBelowText(besideWidth = 179, longestWordWidth = 180))
        assertTrue(isPermissionButtonBelowText(besideWidth = 0, longestWordWidth = 180))
    }
}
