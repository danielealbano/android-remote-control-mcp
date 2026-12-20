package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermission
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ALL_TOOL_CATEGORIES
import com.danielealbano.androidremotecontrolmcp.mcp.tools.toolDisplayNameRes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("McpToolsSettings helpers")
class McpToolsSettingsHelpersTest {
    @Test
    fun `every listed tool has its Settings name, and a tool not listed has none`() {
        ALL_TOOL_CATEGORIES.flatMap { it.tools }.forEach {
            assertEquals(it.displayName, toolDisplayNameRes(it.toolName))
        }
        assertEquals(R.string.mcp_tool_tap, toolDisplayNameRes("tap"))
        assertNull(toolDisplayNameRes("not_a_tool"))
    }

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
                calendar = false,
                appList = true,
            )
        assertTrue(isPermissionGranted(OptionalToolPermission.CONTACTS, granted))
        assertFalse(isPermissionGranted(OptionalToolPermission.LOCATION, granted))
        assertFalse(isPermissionGranted(OptionalToolPermission.CONTACTS, granted - OptionalToolPermission.CONTACTS))
    }

    @Test
    fun `the calls category lists the calls tools, follows the calls permission and the calling feature`() {
        val calls = ALL_TOOL_CATEGORIES.single { it.header == R.string.mcp_tools_category_calls }
        val names = calls.tools.map { it.toolName }

        assertEquals(OptionalToolPermissions.TOOLS_BY_PERMISSION.getValue(OptionalToolPermission.CALLS), names.toSet())
        assertEquals(8, names.size)
        val granted =
            OptionalToolPermissions.grantedPermissions(
                camera = false,
                microphone = false,
                location = false,
                notificationListener = false,
                contacts = false,
                calls = true,
                calendar = false,
                appList = true,
            )
        assertTrue(isPermissionGranted(OptionalToolPermission.CALLS, granted))
        assertFalse(isPermissionGranted(OptionalToolPermission.CALLS, granted - OptionalToolPermission.CALLS))
        assertEquals(listOf("search_call_log"), names.filter { OptionalToolPermissions.isToolSupported(it, false) })
        assertEquals(names, names.filter { OptionalToolPermissions.isToolSupported(it, true) })
    }

    @Test
    fun `the calendar category lists the calendar tools and follows the calendar permission`() {
        val calendar = ALL_TOOL_CATEGORIES.single { it.header == R.string.mcp_tools_category_calendar }
        val names = calendar.tools.map { it.toolName }

        val gated = OptionalToolPermissions.TOOLS_BY_PERMISSION.getValue(OptionalToolPermission.CALENDAR)
        assertEquals(gated, names.toSet())
        assertEquals(10, names.size)
        val granted =
            OptionalToolPermissions.grantedPermissions(
                camera = false,
                microphone = false,
                location = false,
                notificationListener = false,
                contacts = false,
                calls = false,
                calendar = true,
                appList = true,
            )
        assertTrue(isPermissionGranted(OptionalToolPermission.CALENDAR, granted))
        assertFalse(isPermissionGranted(OptionalToolPermission.CALENDAR, granted - OptionalToolPermission.CALENDAR))
    }

    @Test
    fun `a category is hidden only when every one of its tools misses its permission`() {
        fun names(header: Int) = ALL_TOOL_CATEGORIES.single { it.header == header }.tools.map { it.toolName }
        val nothingGranted: (OptionalToolPermission) -> Boolean = { false }
        val everythingGranted: (OptionalToolPermission) -> Boolean = { true }

        // App management: only list_apps needs a permission, so its tool row carries the note, not the category
        assertFalse(isCategoryHiddenByPermissions(names(R.string.mcp_tools_category_app_management), nothingGranted))
        assertTrue(isCategoryHiddenByPermissions(names(R.string.mcp_tools_category_camera), nothingGranted))
        assertFalse(isCategoryHiddenByPermissions(names(R.string.mcp_tools_category_camera), everythingGranted))
        assertFalse(isCategoryHiddenByPermissions(names(R.string.mcp_tools_category_touch), nothingGranted))
        assertFalse(isCategoryHiddenByPermissions(emptyList(), nothingGranted))
    }
}
