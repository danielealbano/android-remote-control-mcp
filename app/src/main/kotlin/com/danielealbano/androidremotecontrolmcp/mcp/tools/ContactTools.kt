package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IDEMPOTENCY_KEY_ARGUMENT
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsManager
import com.danielealbano.androidremotecontrolmcp.services.mcp.ContactsToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject

/** A Google group not uploaded yet, which a contact cannot join (Google's sync would remove the contact). */
private const val GROUP_NOT_SYNCED_MESSAGE =
    "The group is not synced with Google yet: try again once it is, usually within a minute"

/** What a contacts tool is, for the wording of its errors (R12). */
internal enum class ContactToolKind(
    val read: Boolean = false,
    val group: Boolean = false,
    val keyed: Boolean = false,
) {
    READ_CONTACTS(read = true),
    READ_GROUPS(read = true, group = true),
    CREATE_CONTACT(keyed = true),
    UPDATE_CONTACT(keyed = true),
    DELETE_CONTACT,
    CREATE_GROUP(group = true, keyed = true),
    CHANGE_GROUP(group = true),
}

/** One contacts tool: its un-prefixed name, description, input schema and handler. */
internal class ContactTool(
    val name: String,
    val description: String,
    val schema: ToolSchema,
    val execute: suspend (arguments: JsonObject?) -> CallToolResult,
)

/**
 * What every contacts tool handler shares: step 1 (placeholder substitution, strict with Privacy Mode on, R8), step 2
 * (`confirm`, R5) and step 5 (the error mapping, R12), and the keyed tools' run through the [IdempotencyStore] (R6).
 */
internal class ContactToolContext(
    val contacts: ContactsToolDeps,
    val privacy: PrivacyToolDeps,
    val prefix: String,
    val limits: LimitsConfig = LimitsConfig(),
) {
    val manager: ContactsManager get() = contacts.contactsManager

    /**
     * Whether Privacy Mode is on: when it is off, the contacts tools refuse no placeholder and detect or redact nothing
     * (known placeholders still resolve, as in every other tool).
     */
    suspend fun privacyEnabled(): Boolean = contacts.privacyModeManager.currentConfig().enabled

    /**
     * Step 1: the arguments with every known placeholder resolved. With Privacy Mode on, a placeholder that does not
     * resolve refuses the call with InvalidParams naming its paths; with it off, it stays as given.
     */
    suspend fun strict(arguments: JsonObject?): ContactArgumentReader =
        ContactArgumentReader(
            StrictArguments.substitute(
                arguments ?: JsonObject(emptyMap()),
                privacy.placeholderSubstitutor,
                refuseUnresolved = privacyEnabled(),
            ),
        )

    /** Step 2: anything but the JSON boolean true (the string "true" included) refuses the deletion. */
    fun requireConfirm(arguments: ContactArgumentReader) {
        if (arguments.optionalBoolean("confirm") != true) {
            ContactArgumentReader.invalid(
                "confirm",
                "must be true, set ONLY after the user explicitly approved this deletion",
            )
        }
    }

    /** Step 5: the manager's value, or the tool error of its failure (never with a cause). */
    fun <T> unwrap(
        result: Result<T>,
        kind: ContactToolKind,
    ): T = result.getOrElse { throw contactToolError(it, kind, prefix) }

    /**
     * Runs a keyed tool: its `idempotency_key` (1 to 200 characters) and arguments as received go to the
     * [IdempotencyStore], which runs [block] (steps 1 to 6) once per key, so a retry gets the recorded result.
     */
    suspend fun keyed(
        toolName: String,
        arguments: JsonObject?,
        block: suspend (arguments: ContactArgumentReader, markStarted: () -> Boolean) -> CallToolResult,
    ): CallToolResult {
        val received = arguments ?: JsonObject(emptyMap())
        val key = ContactArgumentReader(received).requireString(IDEMPOTENCY_KEY_ARGUMENT)
        if (key.length !in 1..CONTACT_KEY_MAX_LENGTH) {
            ContactArgumentReader.invalid(IDEMPOTENCY_KEY_ARGUMENT, "must be 1 to $CONTACT_KEY_MAX_LENGTH characters")
        }
        return contacts.idempotencyStore.runOnce(toolName, key, received) { markStarted ->
            block(strict(received), markStarted)
        }
    }
}

/**
 * The tool error of a contacts failure, worded per R12 for [kind]. It carries no cause: the SDK logs a tool exception
 * with its cause chain, and provider messages can hold contact data. A keyed tool's unknown outcome is recorded under
 * its key ([IdempotencyStore.RecordedFailure]).
 */
internal fun contactToolError(
    error: Throwable,
    kind: ContactToolKind,
    prefix: String,
): Exception =
    when (error) {
        is ContactsError.PermissionDenied -> McpToolException.PermissionDenied("Contacts permission is not granted")
        is ContactsError.TooLarge -> McpToolException.InvalidParams(tooLargeMessage(kind, prefix))
        is ContactsError.Failed -> failedError(error.reason, kind, prefix)
        is ContactsError.NotFound -> McpToolException.ActionFailed("${error.kind.argument} not found")
        is ContactsError.ReadOnly -> McpToolException.InvalidParams(readOnlyMessage(error.kind))
        is ContactsError.Invalid -> McpToolException.InvalidParams("${error.path}: ${error.rule}")
        is ContactsError.GroupNotSynced -> McpToolException.ActionFailed(GROUP_NOT_SYNCED_MESSAGE)
        else -> McpToolException.ActionFailed("The contacts provider refused the change")
    }

private fun tooLargeMessage(
    kind: ContactToolKind,
    prefix: String,
): String =
    when {
        kind.group -> {
            "The title is too long: shorten it"
        }

        kind == ContactToolKind.CREATE_CONTACT -> {
            "Too many or too large entries in one contact: create it with fewer entries and add the rest with " +
                "${prefix}${ContactToolNames.UPDATE}, or shorten the longest values"
        }

        else -> {
            "Too many or too large changes in one call: split them into several ${prefix}${ContactToolNames.UPDATE} " +
                "calls or shorten the longest values"
        }
    }

private fun failedError(
    reason: ContactsError.Failed.Reason,
    kind: ContactToolKind,
    prefix: String,
): Exception {
    val check =
        if (kind.group) {
            "${prefix}${ContactToolNames.LIST_GROUPS}"
        } else {
            "${prefix}${ContactToolNames.GET} or ${prefix}${ContactToolNames.SEARCH}"
        }
    return when (reason) {
        ContactsError.Failed.Reason.CHANGED -> {
            val subject = if (kind.group) "group" else "contact"
            val reader = if (kind.group) ContactToolNames.LIST_GROUPS else ContactToolNames.GET
            McpToolException.ActionFailed("The $subject changed during this call: read it again with $prefix$reader")
        }

        ContactsError.Failed.Reason.REFUSED -> {
            val message =
                if (kind.read) "The contacts provider could not be read" else "The contacts provider refused the change"
            McpToolException.ActionFailed(message)
        }

        ContactsError.Failed.Reason.UNKNOWN -> {
            val retry = if (kind.keyed) " with a new $IDEMPOTENCY_KEY_ARGUMENT" else ""
            val error = McpToolException.ActionFailed("The outcome is unknown: check with $check before retrying$retry")
            if (kind.keyed) IdempotencyStore.RecordedFailure(error) else error
        }
    }
}

private fun readOnlyMessage(kind: ContactsError.ReadOnlyKind): String =
    when (kind) {
        ContactsError.ReadOnlyKind.ACCOUNT -> "The account is read-only"
        ContactsError.ReadOnlyKind.ENTRY -> "entry_id belongs to a read-only entry"
        ContactsError.ReadOnlyKind.NAME -> "The name of this part is read-only"
        ContactsError.ReadOnlyKind.NOTE -> "The note of this part is read-only"
        ContactsError.ReadOnlyKind.SYSTEM_GROUP -> "The group is a system group"
        ContactsError.ReadOnlyKind.MEMBERSHIP -> "The membership of this group is read-only"
    }

/** Registers every enabled contacts tool. Gating on the contacts permissions is in [perms] already (R2). */
fun registerContactTools(
    registrar: LoggedToolRegistrar,
    contacts: ContactsToolDeps,
    privacy: PrivacyToolDeps,
    toolNamePrefix: String,
    perms: ToolPermissionsConfig,
    limits: LimitsConfig = LimitsConfig(),
) {
    val context = ContactToolContext(contacts, privacy, toolNamePrefix, limits)
    (contactReadTools(context) + contactWriteTools(context) + contactGroupTools(context))
        .filter { perms.isToolEnabled(it.name) }
        .forEach { tool ->
            registrar.addTool(tool.name, "$toolNamePrefix${tool.name}", tool.description, tool.schema) { request ->
                tool.execute(request.arguments)
            }
        }
}
