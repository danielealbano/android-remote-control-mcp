package com.danielealbano.androidremotecontrolmcp.mcp.tools

/**
 * Surfaces MCP tool activity without showing tool arguments or results.
 * Only opening an app may show its installed display name.
 * Implementations must be non-blocking so they never delay a tool invocation.
 */
interface ToolCallIndicator {
    fun onToolCallStarted(toolName: String)

    fun onToolCallStarted(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) = onToolCallStarted(toolName)

    fun onToolCallFinished(toolName: String)

    fun onToolCallFinished(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) = onToolCallFinished(toolName)

    /** Changes the displayed label without representing a new tool invocation. */
    fun onActiveToolChanged(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) = onToolCallStarted(toolName, appTarget)

    fun setEnabled(enabled: Boolean) = Unit

    companion object {
        val NONE: ToolCallIndicator =
            object : ToolCallIndicator {
                override fun onToolCallStarted(toolName: String) = Unit

                override fun onToolCallFinished(toolName: String) = Unit
            }
    }
}

/** An open-app call's private lookup target. Reference identity distinguishes concurrent opens of the same app. */
class ToolCallAppTarget(
    val packageId: String,
)
