package com.danielealbano.androidremotecontrolmcp.mcp

/**
 * What keeps the MCP server in use: the authorized tool calls, whatever their parameters and their outcome, and the
 * shell commands, the ones running in the background included. Connecting, listing the tools and requests that fail
 * the authentication are not use.
 */
interface ServerActivity {
    /**
     * Counts the server as in use until the returned handle is closed; null when it can no longer be used, because it
     * was not used for the time the user set and is stopping.
     */
    fun begin(): AutoCloseable?

    companion object {
        private val NOT_COUNTED = AutoCloseable {}

        /** Counts nothing and never refuses. */
        val NONE: ServerActivity =
            object : ServerActivity {
                override fun begin(): AutoCloseable = NOT_COUNTED
            }
    }
}
