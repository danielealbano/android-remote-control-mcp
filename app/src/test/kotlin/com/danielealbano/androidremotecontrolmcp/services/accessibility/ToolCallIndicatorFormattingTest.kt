package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.mcp.tools.SCREEN_STATE_SCREENSHOT_INDICATOR
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ToolCallIndicatorFormattingTest {
    private val resources =
        mockk<Resources> {
            every { getString(R.string.tool_call_action_read_screen) } returns "Reading the screen"
            every { getString(R.string.tool_call_action_screenshot) } returns "Taking a screenshot"
            every { getString(R.string.tool_call_action_open_app) } returns "Opening an app"
            every { getString(R.string.tool_call_action_tap) } returns "Tapping the screen"
            every { getString(R.string.tool_call_action_swipe) } returns "Swiping"
            every { getString(R.string.tool_call_action_press_back) } returns "Tornando indietro"
            every { getString(R.string.tool_call_action_generic) } returns "Using a tool"
        }
    private val packageManager = mockk<PackageManager>()
    private val appInfo = mockk<ApplicationInfo>()

    @Test
    fun `the overlay describes active tools without showing request arguments`() {
        assertEquals("Reading the screen", toolCallIndicatorText("get_screen_state", resources))
        assertEquals("Taking a screenshot", toolCallIndicatorText("get_node_screenshots", resources))
        assertEquals("Taking a screenshot", toolCallIndicatorText(SCREEN_STATE_SCREENSHOT_INDICATOR, resources))
        assertEquals("Opening an app", toolCallIndicatorText("open_app", resources))
        assertEquals("Tapping the screen", toolCallIndicatorText("tap_node", resources))
        assertEquals("Swiping", toolCallIndicatorText("swipe", resources))
        assertEquals("Tornando indietro", toolCallIndicatorText("press_back", resources))
    }

    @Test
    fun `an unknown tool gets only the generic action and never its id`() {
        assertEquals("Using a tool", toolCallIndicatorText("not_a_tool", resources))
    }

    @Test
    fun `opening an installed app may show its PackageManager label but not the package id`() {
        every {
            packageManager.getApplicationInfo(APP_PACKAGE, PackageManager.ApplicationInfoFlags.of(0))
        } returns appInfo
        every { packageManager.getApplicationLabel(appInfo) } returns " \u202eCalculator\r\nFree  "
        every {
            resources.getString(R.string.tool_call_action_open_named_app, "Calculator Free")
        } returns "Opening Calculator Free"

        assertEquals(
            "Opening Calculator Free",
            toolCallIndicatorText("open_app", resources, APP_PACKAGE, packageManager),
        )
    }

    @Test
    fun `a missing or hidden app only shows the original generic opening action`() {
        every {
            packageManager.getApplicationInfo(APP_PACKAGE, PackageManager.ApplicationInfoFlags.of(0))
        } throws PackageManager.NameNotFoundException()

        assertEquals("Opening an app", toolCallIndicatorText("open_app", resources, APP_PACKAGE, packageManager))
    }

    @Test
    fun `the overlay never prints a package id returned as the fallback label`() {
        every {
            packageManager.getApplicationInfo(APP_PACKAGE, PackageManager.ApplicationInfoFlags.of(0))
        } returns appInfo
        every { packageManager.getApplicationLabel(appInfo) } returns APP_PACKAGE

        assertEquals("Opening an app", toolCallIndicatorText("open_app", resources, APP_PACKAGE, packageManager))
    }

    @Test
    fun `an app label loses its format characters but keeps the joiners its script needs`() {
        every {
            packageManager.getApplicationInfo(APP_PACKAGE, PackageManager.ApplicationInfoFlags.of(0))
        } returns appInfo
        val label = "\u200fEvil\u200b App\ufeff\u200e\u2060 \u0915\u094d\u200d\u0937\u200c\u093e"
        every { packageManager.getApplicationLabel(appInfo) } returns label
        val expected = "Evil App \u0915\u094d\u200d\u0937\u200c\u093e"
        every { resources.getString(R.string.tool_call_action_open_named_app, expected) } returns "Opening $expected"

        assertEquals(
            "Opening $expected",
            toolCallIndicatorText("open_app", resources, APP_PACKAGE, packageManager),
        )
    }

    @Test
    fun `an app label is cut to 48 characters only after its format characters are dropped`() {
        every {
            packageManager.getApplicationInfo(APP_PACKAGE, PackageManager.ApplicationInfoFlags.of(0))
        } returns appInfo
        val fits = "a".repeat(48)
        every { packageManager.getApplicationLabel(appInfo) } returns "\u200b" + fits + "\u200f\ufeff"
        every { resources.getString(R.string.tool_call_action_open_named_app, fits) } returns "Opening $fits"
        assertEquals("Opening $fits", toolCallIndicatorText("open_app", resources, APP_PACKAGE, packageManager))

        val cut = "b".repeat(48) + "\u2026"
        every { packageManager.getApplicationLabel(appInfo) } returns "b".repeat(60)
        every { resources.getString(R.string.tool_call_action_open_named_app, cut) } returns "Opening $cut"
        assertEquals("Opening $cut", toolCallIndicatorText("open_app", resources, APP_PACKAGE, packageManager))
    }

    @Test
    fun `non-app actions do not look up even a supplied package`() {
        assertEquals("Swiping", toolCallIndicatorText("swipe", resources, APP_PACKAGE, packageManager))
        verify { packageManager wasNot Called }
    }

    private companion object {
        const val APP_PACKAGE = "com.example.calculator"
    }
}
