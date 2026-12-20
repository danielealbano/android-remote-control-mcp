package com.danielealbano.androidremotecontrolmcp.mcp.tools

/**
 * Serializes overlapping tool-call transitions and keeps the delegate on the most recently started
 * active tool. Delegate failures are swallowed so an optional visual indicator remains best-effort.
 */
class ReferenceCountedToolCallIndicator(
    private val delegate: ToolCallIndicator,
) : ToolCallIndicator {
    private val lock = Any()
    private val activeTools = mutableListOf<ActiveTool>()

    private data class ActiveTool(
        val name: String,
        val appTarget: ToolCallAppTarget?,
    )

    override fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            runCatching { delegate.setEnabled(enabled) }
        }
    }

    override fun onToolCallStarted(toolName: String) = onToolCallStarted(toolName, null)

    override fun onToolCallStarted(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) {
        synchronized(lock) {
            activeTools += ActiveTool(toolName, appTarget)
            runCatching { delegate.onToolCallStarted(toolName, appTarget) }
        }
    }

    override fun onToolCallFinished(toolName: String) = onToolCallFinished(toolName, null)

    override fun onToolCallFinished(
        toolName: String,
        appTarget: ToolCallAppTarget?,
    ) {
        synchronized(lock) {
            val index = activeTools.lastIndexOf(ActiveTool(toolName, appTarget))
            if (index >= 0) {
                val wasDisplayed = index == activeTools.lastIndex
                activeTools.removeAt(index)
                if (wasDisplayed) {
                    val nextTool = activeTools.lastOrNull()
                    runCatching {
                        if (nextTool == null) {
                            delegate.onToolCallFinished(toolName)
                        } else {
                            delegate.onActiveToolChanged(nextTool.name, nextTool.appTarget)
                        }
                    }
                }
            }
        }
    }
}
