package com.danielealbano.androidremotecontrolmcp.mcp.tools

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The call log types `search_call_log` accepts (voicemail rows are hidden from normal apps). */
internal val SEARCHABLE_CALL_TYPES =
    listOf("incoming", "outgoing", "missed", "rejected", "blocked", "answered_elsewhere")

private fun JsonObjectBuilder.property(
    name: String,
    type: String,
    description: String,
) {
    putJsonObject(name) {
        put("type", type)
        put("description", description)
    }
}

private fun JsonObjectBuilder.confirmProperty(sentence: String) = property("confirm", "boolean", sentence)

private fun confirmOnly(sentence: String): ToolSchema =
    ToolSchema(properties = buildJsonObject { confirmProperty(sentence) }, required = listOf("confirm"))

private val noArguments: JsonObject = buildJsonObject { }

/** The input schemas of the calls tools. */
internal object CallToolSchemas {
    val listAccounts = ToolSchema(properties = noArguments, required = emptyList())

    val simNumbers = confirmOnly(SIM_NUMBERS_CONFIRM_SENTENCE)

    val callState = ToolSchema(properties = noArguments, required = emptyList())

    val place =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("number", "string", "The number or code to call, as given")
                    putJsonObject("account_id") {
                        put("type", "integer")
                        put("minimum", 1)
                        put(
                            "description",
                            "The SIM to call from; without it Android uses the default SIM or asks the user",
                        )
                    }
                    property("speaker", "boolean", "Start the call on speakerphone (default false)")
                    putJsonObject("idempotency_key") {
                        put("type", "string")
                        put("minLength", 1)
                        put("maxLength", CONTACT_KEY_MAX_LENGTH)
                        put("description", CONTACT_KEY_SENTENCE)
                    }
                    confirmProperty(CALL_CONFIRM_SENTENCE)
                },
            required = listOf("number", "idempotency_key", "confirm"),
        )

    val answer = confirmOnly(CALL_CONFIRM_SENTENCE)

    val reject = confirmOnly(CALL_CONFIRM_SENTENCE)

    val end = confirmOnly(CALL_CONFIRM_SENTENCE)

    val searchLog =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("number", "string", "Only calls with this number, in any format")
                    putJsonObject("types") {
                        put("type", "array")
                        put("minItems", 1)
                        putJsonObject("items") {
                            put("type", "string")
                            putJsonArray("enum") { SEARCHABLE_CALL_TYPES.forEach { add(it) } }
                        }
                        put("description", "Only calls of these types")
                    }
                    property("from", "string", "Only calls from this ISO-8601 date-time with offset (inclusive)")
                    property("to", "string", "Only calls before this ISO-8601 date-time with offset (exclusive)")
                    property("limit", "integer", "Calls per page, up to the page size limit in the app (default 50)")
                    property("offset", "integer", "Calls to skip, from 0 (default 0)")
                },
            required = emptyList(),
        )
}
