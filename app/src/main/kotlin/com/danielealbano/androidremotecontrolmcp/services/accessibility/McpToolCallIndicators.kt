package com.danielealbano.androidremotecontrolmcp.services.accessibility

import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolCallAppTarget
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolCallIndicator
import kotlinx.coroutines.CoroutineScope

/** Fans out activity to independently owned visual and screen-awake components. */
internal class McpToolCallIndicators(
    scope: CoroutineScope,
    timeoutSeconds: Int,
    bannerWaitSeconds: Int,
) : ToolCallIndicator {
    private val visual = AccessibilityToolCallIndicator(bannerWaitSeconds)
    private val awake =
        if (timeoutSeconds > 0) ScreenAwakeToolCallIndicator(scope, timeoutSeconds) else null

    override fun onToolCallStarted(toolName: String) = onToolCallStarted(toolName, null)

    override fun onToolCallStarted(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) {
        awake?.onToolCallStarted(toolName)
        visual.onToolCallStarted(toolName, appTarget)
    }

    override fun onToolCallFinished(toolName: String) {
        awake?.onToolCallFinished(toolName)
        visual.onToolCallFinished(toolName)
    }

    override fun setEnabled(enabled: Boolean) = visual.setEnabled(enabled)

    override fun onActiveToolChanged(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) = visual.onActiveToolChanged(toolName, appTarget)

    fun close() {
        awake?.close()
    }
}
