package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.mcp.IDEMPOTENCY_KEY_ARGUMENT
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal const val SMS_DEFAULT_LIMIT = 50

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
    private fun JsonObjectBuilder.contact() {
        property("include_contact", "boolean", "Include a matching contact with Contacts permission (default false)")
    }

    val list =
        ToolSchema(
            properties =
                buildJsonObject {
                    contact()
                    property("number", "string", "Local or international number, or exact sender ID")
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
                    property(
                        "limit",
                        "integer",
                        "Page size, default $SMS_DEFAULT_LIMIT, up to the page size limit in the app",
                    ) {
                        put("minimum", 1)
                        put("default", SMS_DEFAULT_LIMIT)
                    }
                },
            required = emptyList(),
        )

    val peek =
        ToolSchema(
            properties =
                buildJsonObject {
                    contact()
                    property("id", "integer", "SMS row ID") { put("minimum", 1) }
                },
            required = listOf("id"),
        )

    fun send(
        accountEnabled: Boolean,
        prefix: String,
    ) = ToolSchema(
        properties =
            buildJsonObject {
                property("number", "string", "Recipient number, passed to Android as given")
                property(
                    "body",
                    "string",
                    "Message to send, up to the SMS body length limit in the app (default 1600 characters). " +
                        "Long SMS can incur multiple charges.",
                ) {
                    put("minLength", 1)
                }
                if (accountEnabled) {
                    val accounts = "$prefix${CallToolNames.LIST_ACCOUNTS}"
                    property("account_id", "integer", "ID from $accounts, defaults to the SMS SIM") {
                        put("minimum", 1)
                    }
                }
                property(
                    "wait_seconds",
                    "integer",
                    "Wait for sending, 0 returns pending immediately; up to the SMS send wait limit in the app",
                ) {
                    put("minimum", 0)
                    put("default", SmsRequest.DEFAULT_WAIT_SECONDS)
                }
                property("delivery_report", "boolean", "Request a carrier delivery report. Charges may apply.") {
                    put("default", false)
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
