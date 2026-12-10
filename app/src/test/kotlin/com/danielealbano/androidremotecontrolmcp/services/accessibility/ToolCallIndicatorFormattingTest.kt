package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ToolCallIndicatorFormattingTest {
    @Test
    fun `formats MCP tool names for display`() {
        assertEquals("Get screen state", formatToolName("get_screen_state"))
        assertEquals("Tap", formatToolName("tap"))
    }

    @Test
    fun `the overlay names a tool as Settings, MCP Tools does, in the user's language, and any other by its id`() {
        val resources = mockk<Resources> { every { getString(R.string.mcp_tool_tap) } returns "Tocco" }

        assertEquals("Tocco", toolCallIndicatorName("tap", resources))
        assertEquals("Not a tool", toolCallIndicatorName("not_a_tool", resources))
    }
}
