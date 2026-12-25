package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

private const val DEFAULT_LIMIT = 50

private val TYPES_BY_NAME: Map<String, CallType> =
    CallType.entries.filter { it.key in SEARCHABLE_CALL_TYPES }.associateBy { it.key }

/** `list_phone_accounts`, `get_sim_phone_numbers`, `get_call_state` and `search_call_log`, with the warning. */
internal fun callReadTools(context: CallToolContext): List<CallTool> =
    listOf(listAccountsTool(context), simNumbersTool(context), callStateTool(context), searchLogTool(context))

private fun listAccountsTool(context: CallToolContext) =
    CallTool(CallToolNames.LIST_ACCOUNTS, CallToolDescriptions.listAccounts(), CallToolSchemas.listAccounts) {
        context.strict(it)
        val accounts = context.unwrap(context.manager.listAccounts())
        McpToolUtils.untrustedTextResult(CallToolJson.accounts(accounts).toString())
    }

private fun simNumbersTool(context: CallToolContext) =
    CallTool(CallToolNames.SIM_NUMBERS, CallToolDescriptions.simNumbers(), CallToolSchemas.simNumbers) {
        context.requireConfirm(ContactArgumentReader(context.strict(it)))
        val numbers = context.unwrap(context.manager.simNumbers())
        McpToolUtils.untrustedTextResult(CallToolJson.simNumbers(numbers).toString())
    }

private fun callStateTool(context: CallToolContext) =
    CallTool(CallToolNames.CALL_STATE, CallToolDescriptions.callState(), CallToolSchemas.callState) {
        context.strict(it)
        val snapshot = context.unwrap(context.manager.callState())
        McpToolUtils.untrustedTextResult(CallToolJson.callState(snapshot, context.calls.callPartyResolver).toString())
    }

private fun searchLogTool(context: CallToolContext) =
    CallTool(CallToolNames.SEARCH_LOG, CallToolDescriptions.searchLog(), CallToolSchemas.searchLog) { arguments ->
        val values = context.strict(arguments)
        val reader = ContactArgumentReader(values)
        val filter = filterOf(values, reader)
        val limit = reader.optionalInt("limit", DEFAULT_LIMIT)
        val maxLimit = context.limits.limit(Limit.PAGE_SIZE)
        if (limit < 1 || (maxLimit != null && limit > maxLimit)) {
            ContactArgumentReader.invalid("limit", maxLimit?.let { "must be 1 to $it" } ?: "must be 1 or more")
        }
        val offset = reader.optionalInt("offset", 0)
        if (offset < 0) ContactArgumentReader.invalid("offset", "must be 0 or more")
        val page = context.unwrap(context.manager.searchCallLog(filter, limit, offset))
        McpToolUtils.untrustedTextResult(CallToolJson.callLog(page, context.calls.callPartyResolver).toString())
    }

private fun filterOf(
    values: JsonObject,
    reader: ContactArgumentReader,
): CallLogFilter {
    val number = reader.optionalString("number")
    if (number != null && number.isBlank()) ContactArgumentReader.invalid("number", "must not be blank")
    val types = if ("types" in values) typesOf(reader) else null
    val from = reader.optionalString("from")?.let { millisOf(it, "from") }
    val to = reader.optionalString("to")?.let { millisOf(it, "to") }
    if (from != null && to != null && to <= from) ContactArgumentReader.invalid("to", "must be after from")
    return CallLogFilter(number, types, from, to)
}

private fun typesOf(reader: ContactArgumentReader): Set<CallType> {
    val values = reader.optionalArray("types")
    if (values.isEmpty()) ContactArgumentReader.invalid("types", "must not be empty")
    return values
        .mapIndexed { index, value ->
            val name = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
            TYPES_BY_NAME[name] ?: ContactArgumentReader.invalid(
                "types[$index]",
                "expected one of ${SEARCHABLE_CALL_TYPES.joinToString("|")}",
            )
        }.toSet()
}

/** An ISO-8601 date-time with offset as epoch milliseconds. */
private fun millisOf(
    text: String,
    path: String,
): Long =
    try {
        OffsetDateTime.parse(text).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        ContactArgumentReader.invalid(path, "expected an ISO-8601 date-time with offset")
    } catch (_: ArithmeticException) {
        ContactArgumentReader.invalid(path, "out of range")
    }
