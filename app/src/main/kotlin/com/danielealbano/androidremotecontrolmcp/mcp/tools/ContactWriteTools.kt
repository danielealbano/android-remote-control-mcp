package com.danielealbano.androidremotecontrolmcp.mcp.tools

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** `create_contact`, `update_contact` and `delete_contact`: their results are server-made ids (R11). */
internal fun contactWriteTools(context: ContactToolContext): List<ContactTool> =
    listOf(createTool(context), updateTool(context), deleteTool(context))

private fun createTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.CREATE,
        ContactToolDescriptions.create(context.prefix),
        ContactToolSchemas.create,
    ) { arguments ->
        context.keyed(ContactToolNames.CREATE, arguments) { reader, markStarted ->
            val request = ContactCreateParams.parse(reader)
            val created =
                context.unwrap(context.manager.createContact(request, markStarted), ContactToolKind.CREATE_CONTACT)
            val json =
                buildJsonObject {
                    put("contact_id", created.contactId)
                    put("raw_contact_id", created.rawContactId)
                }
            McpToolUtils.textResult(json.toString())
        }
    }

private fun updateTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.UPDATE,
        ContactToolDescriptions.update(context.prefix),
        ContactToolSchemas.update,
    ) { arguments ->
        context.keyed(ContactToolNames.UPDATE, arguments) { reader, markStarted ->
            val contactId = reader.requireId("contact_id")
            val accountId = reader.optionalString("account_id")
            val operations = ContactOperationParams.parse(reader)
            val updated =
                context.unwrap(
                    context.manager.updateContact(contactId, accountId, operations, markStarted),
                    ContactToolKind.UPDATE_CONTACT,
                )
            val json =
                buildJsonObject {
                    put("contact_id", updated.contactId)
                    put("raw_contact_id", updated.rawContactId)
                    putJsonArray("added_entry_ids") { updated.addedEntryIds.forEach { add(it) } }
                }
            McpToolUtils.textResult(json.toString())
        }
    }

private fun deleteTool(context: ContactToolContext) =
    ContactTool(ContactToolNames.DELETE, ContactToolDescriptions.delete(), ContactToolSchemas.delete) { arguments ->
        val reader = context.strict(arguments)
        context.requireConfirm(reader)
        val contactId = reader.requireId("contact_id")
        context.unwrap(context.manager.deleteContact(contactId), ContactToolKind.DELETE_CONTACT)
        McpToolUtils.textResult(buildJsonObject { put("deleted_contact_id", contactId) }.toString())
    }
