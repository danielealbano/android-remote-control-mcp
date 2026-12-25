package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IDEMPOTENCY_KEY_ARGUMENT
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import com.danielealbano.androidremotecontrolmcp.services.mcp.CallsToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject

/** One calls tool: its un-prefixed name, description, input schema and handler. */
internal class CallTool(
    val name: String,
    val description: String,
    val schema: ToolSchema,
    val execute: suspend (arguments: JsonObject?) -> CallToolResult,
)

/**
 * What every calls tool handler shares: the strict arguments (refusing unresolved placeholders only with Privacy Mode
 * on), `confirm`, the error mapping, and `place_call`'s run through the
 * [com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore].
 */
internal class CallToolContext(
    val calls: CallsToolDeps,
    val privacy: PrivacyToolDeps,
    val prefix: String,
    val limits: LimitsConfig = LimitsConfig(),
) {
    val manager: CallsManager get() = calls.callsManager

    /** The arguments with every known placeholder resolved; with Privacy Mode on, an unresolved one is refused. */
    suspend fun strict(arguments: JsonObject?): JsonObject =
        StrictArguments.substitute(
            arguments ?: JsonObject(emptyMap()),
            privacy.placeholderSubstitutor,
            refuseUnresolved = calls.privacyModeManager.currentConfig().enabled,
        )

    /** Anything but the JSON boolean true refuses the call action. */
    fun requireConfirm(arguments: ContactArgumentReader) {
        if (arguments.optionalBoolean("confirm") != true) {
            ContactArgumentReader.invalid("confirm", "must be true, set ONLY after the user explicitly asked for this")
        }
    }

    /** The manager's value, or the tool error of its failure (never with a cause). */
    fun <T> unwrap(result: Result<T>): T = result.getOrElse { throw callToolError(it, prefix) }

    /**
     * Runs a keyed tool: its `idempotency_key` (1 to 200 characters) and arguments as received go to the store, which
     * runs [block] once per key, so a retry gets the recorded result.
     */
    suspend fun keyed(
        toolName: String,
        arguments: JsonObject?,
        block: suspend (arguments: JsonObject, markStarted: () -> Boolean) -> CallToolResult,
    ): CallToolResult {
        val received = arguments ?: JsonObject(emptyMap())
        val key = ContactArgumentReader(received).requireString(IDEMPOTENCY_KEY_ARGUMENT)
        if (key.length !in 1..CONTACT_KEY_MAX_LENGTH) {
            ContactArgumentReader.invalid(IDEMPOTENCY_KEY_ARGUMENT, "must be 1 to $CONTACT_KEY_MAX_LENGTH characters")
        }
        return calls.idempotencyStore.runOnce(toolName, key, received) { markStarted ->
            block(strict(received), markStarted)
        }
    }
}

/** The tool error of a calls failure. It carries no cause: the SDK logs a tool exception with its cause chain. */
internal fun callToolError(
    error: Throwable,
    prefix: String,
): Exception =
    when (error) {
        is CallsError.PermissionDenied -> {
            McpToolException.PermissionDenied("Calls permission is not granted")
        }

        is CallsError.AccountNotFound -> {
            McpToolException.ActionFailed("account_id not found")
        }

        is CallsError.NoRingingCall -> {
            McpToolException.ActionFailed("No call is ringing")
        }

        is CallsError.AnotherCallInProgress -> {
            McpToolException.ActionFailed(
                "Another call is in progress: Android would end it, not the ringing call. Use " +
                    "${prefix}${CallToolNames.ANSWER}, or let the call ring",
            )
        }

        is CallsError.CallRinging -> {
            McpToolException.ActionFailed(
                "A call is ringing: use ${prefix}${CallToolNames.ANSWER}, or ${prefix}${CallToolNames.REJECT} " +
                    "when no other call is in progress",
            )
        }

        is CallsError.NoCall -> {
            McpToolException.ActionFailed("No call in progress")
        }

        is CallsError.NotEnded -> {
            McpToolException.ActionFailed(notEndedMessage(error.rejecting))
        }

        is CallsError.Refused -> {
            McpToolException.ActionFailed(refusedMessage(error.read))
        }

        is CallsError.CallLogUnreadable -> {
            McpToolException.ActionFailed("The call log could not be read")
        }

        else -> {
            McpToolException.ActionFailed("Android refused the call action")
        }
    }

private fun notEndedMessage(rejecting: Boolean): String =
    if (rejecting) {
        "Android did not reject the call"
    } else {
        "Android did not end the call (emergency and app calls cannot be ended)"
    }

private fun refusedMessage(read: Boolean): String =
    if (read) {
        "The phone state could not be read"
    } else {
        "Android refused the call action"
    }

/** Registers every enabled calls tool. Gating on the calls permissions and the calling feature is in [perms]. */
fun registerCallTools(
    registrar: LoggedToolRegistrar,
    calls: CallsToolDeps,
    privacy: PrivacyToolDeps,
    toolNamePrefix: String,
    perms: ToolPermissionsConfig,
    limits: LimitsConfig = LimitsConfig(),
) {
    val context = CallToolContext(calls, privacy, toolNamePrefix, limits)
    (callReadTools(context) + callActionTools(context))
        .filter { perms.isToolEnabled(it.name) }
        .forEach { tool ->
            registrar.addTool(tool.name, "$toolNamePrefix${tool.name}", tool.description, tool.schema) { request ->
                tool.execute(request.arguments)
            }
        }
}
