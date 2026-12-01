package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val MAX_KEY_LENGTH = 200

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

private fun JsonObjectBuilder.idProperty(
    name: String,
    description: String,
) {
    putJsonObject(name) {
        put("type", "integer")
        put("minimum", 1)
        put("description", description)
    }
}

private fun JsonObjectBuilder.keyProperty() {
    putJsonObject("idempotency_key") {
        put("type", "string")
        put("minLength", 1)
        put("maxLength", MAX_KEY_LENGTH)
        put("description", CONTACT_KEY_SENTENCE)
    }
}

private fun JsonObjectBuilder.confirmProperty() = property("confirm", "boolean", CONTACT_CONFIRM_SENTENCE)

/** The string fields of [kinds], with each typed kind's type names as an enum of `type`. */
private fun JsonObjectBuilder.entryProperties(kinds: Collection<ContactEntryKind>) {
    val types = kinds.flatMap { ContactEntryParams.typesOf(it) }.distinct()
    kinds.flatMap { ContactEntryParams.fieldsOf(it) }.distinct().forEach { field ->
        putJsonObject(field) {
            put("type", "string")
            if (field == "type") putJsonArray("enum") { types.forEach { add(it) } }
        }
    }
}

private fun entrySchema(kind: ContactEntryKind): JsonObject =
    buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { entryProperties(listOf(kind)) }
    }

/** The input schemas of the contacts tools. */
internal object ContactToolSchemas {
    val listAccounts = ToolSchema(properties = buildJsonObject { }, required = emptyList())

    val search =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("query", "string", "Text to find; missing or blank lists everyone")
                    property("limit", "integer", "Contacts per page, 1 to 200 (default 50)")
                    property("offset", "integer", "Contacts to skip, from 0 (default 0)")
                },
            required = emptyList(),
        )

    val get =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("contact_id", "The contact")
                    property("include_photo", "boolean", "Also return the contact's photo (default false)")
                },
            required = listOf("contact_id"),
        )

    val create =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("account_id", "string", "A writable account")
                    keyProperty()
                    ContactEntryKind.entries.forEach { kind ->
                        if (kind.single) {
                            put(kind.key, entrySchema(kind))
                        } else {
                            putJsonObject(kind.key) {
                                put("type", "array")
                                put("items", entrySchema(kind))
                            }
                        }
                    }
                    property("starred", "boolean", "Star the contact")
                    putJsonObject("group_ids") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "integer") }
                        put("description", "Groups of the account to add the contact to")
                    }
                },
            required = listOf("account_id", "idempotency_key"),
        )

    val update =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("contact_id", "The contact")
                    keyProperty()
                    property("account_id", "string", "The account of the part to write to, when needed")
                    putJsonObject("operations") {
                        put("type", "array")
                        put("minItems", 1)
                        putJsonObject("items") {
                            put("type", "object")
                            putJsonObject("properties") {
                                putJsonObject("op") {
                                    put("type", "string")
                                    putJsonArray("enum") { CONTACT_OPERATION_PARSERS.keys.forEach { add(it) } }
                                }
                                entryProperties(ContactEntryKind.entries)
                                idProperty("entry_id", "remove_entry: the entry")
                                idProperty("group_id", "add_to_group, remove_from_group: the group")
                                property("starred", "boolean", "set_starred: star or unstar the whole contact")
                            }
                            putJsonArray("required") { add("op") }
                        }
                    }
                },
            required = listOf("contact_id", "idempotency_key", "operations"),
        )

    val delete =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("contact_id", "The contact")
                    confirmProperty()
                },
            required = listOf("contact_id", "confirm"),
        )

    val listGroups =
        ToolSchema(
            properties = buildJsonObject { property("account_id", "string", "Only the groups of this account") },
            required = emptyList(),
        )

    val createGroup =
        ToolSchema(
            properties =
                buildJsonObject {
                    property("account_id", "string", "A writable account")
                    property("title", "string", "The group's title")
                    keyProperty()
                },
            required = listOf("account_id", "title", "idempotency_key"),
        )

    val renameGroup =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("group_id", "The group")
                    property("title", "string", "The new title")
                },
            required = listOf("group_id", "title"),
        )

    val deleteGroup =
        ToolSchema(
            properties =
                buildJsonObject {
                    idProperty("group_id", "The group")
                    confirmProperty()
                },
            required = listOf("group_id", "confirm"),
        )
}
