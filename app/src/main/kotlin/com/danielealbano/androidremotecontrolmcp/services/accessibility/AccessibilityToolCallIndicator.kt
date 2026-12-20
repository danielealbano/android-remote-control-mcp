package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.os.Handler
import android.os.Looper
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolCallAppTarget
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolCallIndicator

/** Displays a touch-through accessibility overlay while an MCP tool is executing. */
class AccessibilityToolCallIndicator(
    private val waitSeconds: Int,
) : ToolCallIndicator {
    @Volatile
    private var enabled = true

    override fun onToolCallStarted(toolName: String) = onToolCallStarted(toolName, null)

    override fun onToolCallStarted(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) {
        if (enabled) {
            if (appTarget == null) {
                McpAccessibilityService.showToolCallIndicator(toolName)
            } else {
                McpAccessibilityService.showToolCallIndicator(toolName, appTarget.packageId)
            }
        }
    }

    override fun onToolCallFinished(toolName: String) {
        if (enabled) McpAccessibilityService.finishToolCallIndicator()
    }

    override fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        McpAccessibilityService.setToolCallIndicatorEnabled(enabled, waitSeconds)
    }
}

/** Serializes awake-overlay operations on the main looper. */
internal fun dispatchAccessibilityAction(action: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        action()
    } else {
        Handler(Looper.getMainLooper()).post { action() }
    }
}
