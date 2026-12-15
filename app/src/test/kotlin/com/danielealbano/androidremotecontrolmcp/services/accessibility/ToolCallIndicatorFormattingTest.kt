package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.mcp.tools.SCREEN_STATE_SCREENSHOT_INDICATOR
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
    fun `the overlay describes active tools without showing request arguments`() {
        val resources =
            mockk<Resources> {
                every { getString(R.string.tool_call_action_read_screen) } returns "Reading the screen"
                every { getString(R.string.tool_call_action_screenshot) } returns "Taking a screenshot"
                every { getString(R.string.tool_call_action_open_app) } returns "Opening an app"
                every { getString(R.string.tool_call_action_tap) } returns "Tapping the screen"
                every { getString(R.string.tool_call_action_swipe) } returns "Swiping"
            }

        assertEquals("Reading the screen", toolCallIndicatorText("get_screen_state", resources))
        assertEquals("Taking a screenshot", toolCallIndicatorText("get_node_screenshots", resources))
        assertEquals("Taking a screenshot", toolCallIndicatorText(SCREEN_STATE_SCREENSHOT_INDICATOR, resources))
        assertEquals("Opening an app", toolCallIndicatorText("open_app", resources))
        assertEquals("Tapping the screen", toolCallIndicatorText("tap_node", resources))
        assertEquals("Swiping", toolCallIndicatorText("swipe", resources))
    }

    @Test
    fun `the overlay falls back to the localized tool name or a readable id`() {
        val resources =
            mockk<Resources> {
                every { getString(R.string.mcp_tool_press_back) } returns "Indietro"
                every { getString(R.string.tool_call_indicator_text, "Indietro") } returns "Controllo MCP · Indietro"
                every {
                    getString(R.string.tool_call_indicator_text, "Not a tool")
                } returns "Controllo MCP · Not a tool"
            }

        assertEquals("Controllo MCP · Indietro", toolCallIndicatorText("press_back", resources))
        assertEquals("Controllo MCP · Not a tool", toolCallIndicatorText("not_a_tool", resources))
    }
}
