package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.mcp.IDEMPOTENCY_KEY_ARGUMENT
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal const val SMS_MAX_LIMIT = 100
internal const val SMS_DEFAULT_LIMIT = 20
internal const val SMS_MAX_BODY = 1600

private fun JsonObjectBuilder.property(
    name: String,
    type: String,
    description: String,
    constraints: JsonObjectBuilder.() -> Unit = {},
) {
    putJsonObject(name) {
        put("type", type)
        put("description", description)
        constraints()
    }
}

internal object SmsToolSchemas {
    val list =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("number", "string", "Exact sender or recipient as stored, including any country prefix")
                    property("mailbox", "string", "Limit to a mailbox, otherwise include all SMS") {
                        putJsonArray("enum") {
                            add("inbox")
                            add("sent")
                            add("draft")
                            add("outbox")
                            add("failed")
                            add("queued")
                        }
                    }
                    property("unread_only", "boolean", "Only unread messages (default false)")
                    property("from", "string", "Inclusive ISO 8601 date and time with offset")
                    property("to", "string", "Exclusive ISO 8601 date and time with offset")
                    property("offset", "integer", "Rows to skip, default 0") { put("minimum", 0) }
                    property("limit", "integer", "Page size, default $SMS_DEFAULT_LIMIT") {
                        put("minimum", 1)
                        put("maximum", SMS_MAX_LIMIT)
                    }
                },
            required = emptyList(),
        )

    val read =
        ToolSchema(
            properties = buildJsonObject { property("id", "integer", "SMS row ID") { put("minimum", 1) } },
            required = listOf("id"),
        )

    val send =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("number", "string", "One recipient, digits with an optional leading +")
                    property("body", "string", "Message to send. Long SMS can incur multiple charges.") {
                        put("minLength", 1)
                        put("maxLength", SMS_MAX_BODY)
                    }
                    property("subscription_id", "integer", "Android subscription ID, defaults to the SMS SIM") {
                        put("minimum", 0)
                    }
                    property(IDEMPOTENCY_KEY_ARGUMENT, "string", CONTACT_KEY_SENTENCE) {
                        put("minLength", 1)
                        put("maxLength", CONTACT_KEY_MAX_LENGTH)
                    }
                    property("confirm", "boolean", "Set true only if the user explicitly asked to send this SMS.")
                },
            required = listOf("number", "body", IDEMPOTENCY_KEY_ARGUMENT, "confirm"),
        )
}
