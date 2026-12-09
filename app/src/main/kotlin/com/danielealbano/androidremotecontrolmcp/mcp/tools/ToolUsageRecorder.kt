package com.danielealbano.androidremotecontrolmcp.mcp.tools

/**
 * Told of every tool call that returned a result that is not an error. Implementations MUST NOT block, so they never
 * delay the call's answer. A plain interface, not a `fun interface`, so a trailing lambda (such as the request id
 * reader of [LoggedToolRegistrar]'s internal constructor) is never converted to it.
 */
interface ToolUsageRecorder {
    fun onToolCallSucceeded()

    companion object {
        val NONE: ToolUsageRecorder =
            object : ToolUsageRecorder {
                override fun onToolCallSucceeded() = Unit
            }
    }
}
