package com.danielealbano.androidremotecontrolmcp.services.shell

import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.utils.UiText

/**
 * A command refused before it started: [error] is what the agent gets, and [logText] the reason for the server log,
 * in the user's language.
 */
internal class ShellStartRefusedException(
    val error: McpToolException,
    val logText: UiText,
) : Exception(error.message, error)
