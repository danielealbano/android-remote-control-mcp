package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.NewEntry

private const val OPERATIONS = "operations"

private fun addOf(
    kind: ContactEntryKind,
    build: (NewEntry) -> ContactOperation,
): (ContactArgumentReader) -> ContactOperation = { reader -> build(ContactEntryParams.parse(kind, reader)) }

/** The `update_contact` operations by their `op`, each reading its fields from the operation object. */
internal val CONTACT_OPERATION_PARSERS: Map<String, (ContactArgumentReader) -> ContactOperation> =
    mapOf(
        "add_phone" to addOf(ContactEntryKind.PHONE, ContactOperation::AddPhone),
        "add_email" to addOf(ContactEntryKind.EMAIL, ContactOperation::AddEmail),
        "add_address" to addOf(ContactEntryKind.ADDRESS, ContactOperation::AddAddress),
        "add_nickname" to addOf(ContactEntryKind.NICKNAME, ContactOperation::AddNickname),
        "add_organization" to addOf(ContactEntryKind.ORGANIZATION, ContactOperation::AddOrganization),
        "add_event" to addOf(ContactEntryKind.EVENT, ContactOperation::AddEvent),
        "add_website" to addOf(ContactEntryKind.WEBSITE, ContactOperation::AddWebsite),
        "add_im" to addOf(ContactEntryKind.IM, ContactOperation::AddIm),
        "add_relation" to addOf(ContactEntryKind.RELATION, ContactOperation::AddRelation),
        "remove_entry" to { reader -> ContactOperation.RemoveEntry(reader.requireId("entry_id")) },
        "set_name" to { reader -> ContactOperation.SetName(ContactEntryParams.parse(ContactEntryKind.NAME, reader)) },
        "set_note" to { reader -> ContactOperation.SetNote(reader.requireString("text")) },
        "set_starred" to { reader ->
            val starred = reader.optionalBoolean("starred")
            ContactOperation.SetStarred(starred ?: ContactArgumentReader.invalid(reader.pathOf("starred"), "required"))
        },
        "add_to_group" to { reader -> ContactOperation.AddToGroup(reader.requireId("group_id")) },
        "remove_from_group" to { reader -> ContactOperation.RemoveFromGroup(reader.requireId("group_id")) },
    )

/** Parses `update_contact`'s `operations`: at least one, each with a known `op` and its fields flat beside it. */
internal object ContactOperationParams {
    fun parse(arguments: ContactArgumentReader): List<ContactOperation> {
        val operations = arguments.optionalObjects(OPERATIONS)
        if (operations.isEmpty()) ContactArgumentReader.invalid(OPERATIONS, "at least one operation is required")
        return operations.map { operation ->
            val parser =
                CONTACT_OPERATION_PARSERS[operation.requireString("op")]
                    ?: ContactArgumentReader.invalid(operation.pathOf("op"), "unknown operation")
            parser(operation)
        }
    }
}
