package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IDEMPOTENCY_KEY_ARGUMENT
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarError
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarManager
import com.danielealbano.androidremotecontrolmcp.services.mcp.CalendarToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject

private const val TOO_LARGE_MESSAGE =
    "Too many or too large changes in one call: split them into several calls or shorten the longest values"

private const val NOT_SYNCED_MESSAGE =
    "The event is not synced yet: try again once it is, usually within a minute"

/** What a calendar tool is, for the wording of its errors (plan 73 R15). */
internal enum class CalendarToolKind(
    val read: Boolean = false,
    val calendar: Boolean = false,
    val keyed: Boolean = false,
) {
    READ_CALENDARS(read = true, calendar = true),
    READ_EVENTS(read = true),
    CREATE_CALENDAR(calendar = true, keyed = true),
    CHANGE_CALENDAR(calendar = true),
    CREATE_EVENT(keyed = true),
    UPDATE_EVENT(keyed = true),
    DELETE_EVENT,
    RESPOND(keyed = true),
}

/** One calendar tool: its un-prefixed name, description, input schema and handler. */
internal class CalendarTool(
    val name: String,
    val description: String,
    val schema: ToolSchema,
    val execute: suspend (arguments: JsonObject?) -> CallToolResult,
)

/**
 * What every calendar tool handler shares: the strict arguments (refusing unresolved placeholders only with Privacy
 * Mode on, R7), `confirm` (R5), the error mapping (R15), and the keyed tools' run through the [IdempotencyStore] (R6).
 */
internal class CalendarToolContext(
    val calendar: CalendarToolDeps,
    val privacy: PrivacyToolDeps,
    val prefix: String,
    val limits: LimitsConfig = LimitsConfig(),
) {
    val manager: CalendarManager get() = calendar.calendarManager

    /** Whether Privacy Mode is on: when it is off, the calendar tools refuse no placeholder and detect nothing. */
    suspend fun privacyEnabled(): Boolean = calendar.privacyModeManager.currentConfig().enabled

    /** The arguments with every known placeholder resolved; with Privacy Mode on, an unresolved one is refused. */
    suspend fun strict(arguments: JsonObject?): JsonObject =
        StrictArguments.substitute(
            arguments ?: JsonObject(emptyMap()),
            privacy.placeholderSubstitutor,
            refuseUnresolved = privacyEnabled(),
        )

    /** Anything but the JSON boolean true (the string "true" included) refuses the deletion. */
    fun requireConfirm(arguments: ContactArgumentReader) {
        if (arguments.optionalBoolean("confirm") != true) {
            ContactArgumentReader.invalid(
                "confirm",
                "must be true, set ONLY after the user explicitly approved this deletion",
            )
        }
    }

    /** The manager's value, or the tool error of its failure (never with a cause). */
    fun <T> unwrap(
        result: Result<T>,
        kind: CalendarToolKind,
    ): T = result.getOrElse { throw calendarToolError(it, kind, prefix) }

    /**
     * Runs a keyed tool: its `idempotency_key` (1 to 200 characters) and arguments as received go to the
     * [IdempotencyStore], which runs [block] once per key, so a retry gets the recorded result.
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
        return calendar.idempotencyStore.runOnce(toolName, key, received) { markStarted ->
            block(strict(received), markStarted)
        }
    }
}

/** Runs [block], a check of the calendar logic on an argument, turning its refusal into InvalidParams. */
internal inline fun <T> calendarParams(block: () -> T): T =
    try {
        block()
    } catch (e: CalendarError.Invalid) {
        ContactArgumentReader.invalid(e.path, e.rule)
    }

/**
 * The tool error of a calendar failure, worded per R15 for [kind]. It carries no cause: the SDK logs a tool exception
 * with its cause chain, and provider messages can hold calendar data. A keyed tool's unknown outcome is recorded under
 * its key ([IdempotencyStore.RecordedFailure]).
 */
internal fun calendarToolError(
    error: Throwable,
    kind: CalendarToolKind,
    prefix: String,
): Exception =
    when (error) {
        is CalendarError.PermissionDenied -> {
            McpToolException.PermissionDenied("Calendar permission is not granted")
        }

        is CalendarError.TooLarge -> {
            McpToolException.InvalidParams(TOO_LARGE_MESSAGE)
        }

        is CalendarError.Failed -> {
            failedError(error.reason, kind, prefix)
        }

        is CalendarError.NotFound -> {
            McpToolException.ActionFailed("${error.kind.argument} not found")
        }

        is CalendarError.ReadOnly -> {
            McpToolException.InvalidParams(readOnlyMessage(error.kind))
        }

        is CalendarError.NotSynced -> {
            McpToolException.ActionFailed(NOT_SYNCED_MESSAGE)
        }

        is CalendarError.NotAttendee -> {
            McpToolException.ActionFailed("You are not an attendee of this event")
        }

        is CalendarError.NotAnOccurrence -> {
            McpToolException.InvalidParams(
                "occurrence_id: not an occurrence of this event, use the event_id " +
                    "${prefix}${CalendarToolNames.SEARCH} returns for it",
            )
        }

        is CalendarError.Invalid -> {
            McpToolException.InvalidParams("${error.path}: ${error.rule}")
        }

        else -> {
            McpToolException.ActionFailed("The calendar provider refused the change")
        }
    }

private fun failedError(
    reason: CalendarError.Failed.Reason,
    kind: CalendarToolKind,
    prefix: String,
): Exception {
    val check =
        if (kind.calendar) {
            "${prefix}${CalendarToolNames.LIST_CALENDARS}"
        } else {
            "${prefix}${CalendarToolNames.GET} or ${prefix}${CalendarToolNames.SEARCH}"
        }
    return when (reason) {
        CalendarError.Failed.Reason.CHANGED -> {
            val subject = if (kind.calendar) "calendar" else "event"
            val reader = if (kind.calendar) CalendarToolNames.LIST_CALENDARS else CalendarToolNames.GET
            McpToolException.ActionFailed("The $subject changed during this call: read it again with $prefix$reader")
        }

        CalendarError.Failed.Reason.REFUSED -> {
            val message =
                if (kind.read) "The calendar could not be read" else "The calendar provider refused the change"
            McpToolException.ActionFailed(message)
        }

        CalendarError.Failed.Reason.UNKNOWN -> {
            val retry = if (kind.keyed) " with a new $IDEMPOTENCY_KEY_ARGUMENT" else ""
            val error = McpToolException.ActionFailed("The outcome is unknown: check with $check before retrying$retry")
            if (kind.keyed) IdempotencyStore.RecordedFailure(error) else error
        }
    }
}

private fun readOnlyMessage(kind: CalendarError.ReadOnlyKind): String =
    when (kind) {
        CalendarError.ReadOnlyKind.CALENDAR -> "The calendar is read-only"
        CalendarError.ReadOnlyKind.NOT_LOCAL -> "Only calendars on the phone can be renamed, recolored or deleted"
    }

/** Registers every enabled calendar tool. Gating on the calendar permissions is in [perms] already (R2). */
fun registerCalendarTools(
    registrar: LoggedToolRegistrar,
    calendar: CalendarToolDeps,
    privacy: PrivacyToolDeps,
    toolNamePrefix: String,
    perms: ToolPermissionsConfig,
    limits: LimitsConfig = LimitsConfig(),
) {
    val context = CalendarToolContext(calendar, privacy, toolNamePrefix, limits)
    (calendarReadTools(context) + calendarWriteTools(context) + calendarEventWriteTools(context))
        .filter { perms.isToolEnabled(it.name) }
        .forEach { tool ->
            registrar.addTool(tool.name, "$toolNamePrefix${tool.name}", tool.description, tool.schema) { request ->
                tool.execute(request.arguments)
            }
        }
}
