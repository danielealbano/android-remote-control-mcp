package com.danielealbano.androidremotecontrolmcp.mcp.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The four contact group tools: the list is device content, the writes return server-made ids (R11). */
internal fun contactGroupTools(context: ContactToolContext): List<ContactTool> =
    listOf(listGroupsTool(context), createGroupTool(context), renameGroupTool(context), deleteGroupTool(context))

/** A group title: required and not blank. */
private fun ContactArgumentReader.title(): String =
    requireString("title").also { if (it.isBlank()) ContactArgumentReader.invalid("title", "must not be blank") }

private fun listGroupsTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.LIST_GROUPS,
        ContactToolDescriptions.listGroups(),
        ContactToolSchemas.listGroups,
    ) { arguments ->
        val reader = context.strict(arguments)
        val accountId = reader.optionalString("account_id")
        val groups = context.unwrap(context.manager.listGroups(accountId), ContactToolKind.READ_GROUPS)
        val json = ContactToolJson.groups(groups, context.privacy.privacyToolGate, context.privacyEnabled())
        McpToolUtils.untrustedTextResult(json.toString())
    }

private fun createGroupTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.CREATE_GROUP,
        ContactToolDescriptions.createGroup(context.prefix),
        ContactToolSchemas.createGroup,
    ) { arguments ->
        context.keyed(ContactToolNames.CREATE_GROUP, arguments) { reader, markStarted ->
            val accountId = reader.requireString("account_id")
            val title = reader.title()
            val groupId =
                context.unwrap(context.manager.createGroup(accountId, title, markStarted), ContactToolKind.CREATE_GROUP)
            McpToolUtils.textResult(buildJsonObject { put("group_id", groupId) }.toString())
        }
    }

private fun renameGroupTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.RENAME_GROUP,
        ContactToolDescriptions.renameGroup(),
        ContactToolSchemas.renameGroup,
    ) { arguments ->
        val reader = context.strict(arguments)
        val groupId = reader.requireId("group_id")
        val title = reader.title()
        context.unwrap(context.manager.renameGroup(groupId, title), ContactToolKind.CHANGE_GROUP)
        McpToolUtils.textResult(buildJsonObject { put("group_id", groupId) }.toString())
    }

private fun deleteGroupTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.DELETE_GROUP,
        ContactToolDescriptions.deleteGroup(),
        ContactToolSchemas.deleteGroup,
    ) { arguments ->
        val reader = context.strict(arguments)
        context.requireConfirm(reader)
        val groupId = reader.requireId("group_id")
        context.unwrap(context.manager.deleteGroup(groupId), ContactToolKind.CHANGE_GROUP)
        McpToolUtils.textResult(buildJsonObject { put("deleted_group_id", groupId) }.toString())
    }
