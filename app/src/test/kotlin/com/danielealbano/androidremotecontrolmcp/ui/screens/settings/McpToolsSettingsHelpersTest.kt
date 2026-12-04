package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermission
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("McpToolsSettings helpers")
class McpToolsSettingsHelpersTest {
    @Test
    fun `the contacts category lists the contacts tools and follows the contacts permission`() {
        val contacts = ALL_TOOL_CATEGORIES.single { it.header == R.string.mcp_tools_category_contacts }

        assertEquals(
            OptionalToolPermissions.TOOLS_BY_PERMISSION.getValue(OptionalToolPermission.CONTACTS),
            contacts.tools.map { it.toolName }.toSet(),
        )
        assertEquals(10, contacts.tools.size)
        val granted =
            OptionalToolPermissions.grantedPermissions(
                camera = false,
                microphone = false,
                location = false,
                notificationListener = false,
                contacts = true,
                calls = false,
            )
        assertTrue(isPermissionGranted(OptionalToolPermission.CONTACTS, granted))
        assertFalse(isPermissionGranted(OptionalToolPermission.LOCATION, granted))
        assertFalse(isPermissionGranted(OptionalToolPermission.CONTACTS, granted - OptionalToolPermission.CONTACTS))
    }
}
