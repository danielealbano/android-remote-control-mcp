package com.danielealbano.androidremotecontrolmcp.mcp.tools

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

private const val DEFAULT_LIMIT = 50
private const val MAX_LIMIT = 200

/** `list_contact_accounts`, `search_contacts` and `get_contact`: their results are device content (R11). */
internal fun contactReadTools(context: ContactToolContext): List<ContactTool> =
    listOf(listAccountsTool(context), searchTool(context), getTool(context))

private fun listAccountsTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.LIST_ACCOUNTS,
        ContactToolDescriptions.listAccounts(),
        ContactToolSchemas.listAccounts,
    ) { arguments ->
        context.strict(arguments)
        val accounts = context.unwrap(context.manager.listAccounts(), ContactToolKind.READ_CONTACTS)
        val json = ContactToolJson.accounts(accounts, context.privacy.privacyToolGate)
        McpToolUtils.untrustedTextResult(json.toString())
    }

private fun searchTool(context: ContactToolContext) =
    ContactTool(ContactToolNames.SEARCH, ContactToolDescriptions.search(), ContactToolSchemas.search) { arguments ->
        val reader = context.strict(arguments)
        val query = reader.optionalString("query")
        val limit = reader.optionalInt("limit", DEFAULT_LIMIT)
        if (limit !in 1..MAX_LIMIT) ContactArgumentReader.invalid("limit", "must be 1 to $MAX_LIMIT")
        val offset = reader.optionalInt("offset", 0)
        if (offset < 0) ContactArgumentReader.invalid("offset", "must be 0 or more")
        val privacyFilter =
            context.contacts.privacyModeManager
                .currentConfig()
                .enabled
        val page =
            context.unwrap(context.manager.search(query, limit, offset, privacyFilter), ContactToolKind.READ_CONTACTS)
        val json = ContactToolJson.searchPage(page, context.privacy.privacyToolGate)
        McpToolUtils.untrustedTextResult(json.toString())
    }

/** With `include_photo`, `photo` is "attached" and the image follows (null without a photo); else no `photo`. */
private fun getTool(context: ContactToolContext) =
    ContactTool(
        ContactToolNames.GET,
        ContactToolDescriptions.get(context.prefix),
        ContactToolSchemas.get,
    ) { arguments ->
        val reader = context.strict(arguments)
        val contactId = reader.requireId("contact_id")
        val includePhoto = reader.optionalBoolean("include_photo") ?: false
        val detail = context.unwrap(context.manager.getContact(contactId, includePhoto), ContactToolKind.READ_CONTACTS)
        val json = ContactToolJson.contact(detail, context.privacy.privacyToolGate)
        val photo = detail.photo
        when {
            !includePhoto -> {
                McpToolUtils.untrustedTextResult(json.toString())
            }

            photo == null -> {
                McpToolUtils.untrustedTextResult(JsonObject(json + ("photo" to JsonNull)).toString())
            }

            else -> {
                McpToolUtils.untrustedTextAndImageResult(
                    JsonObject(json + ("photo" to JsonPrimitive("attached"))).toString(),
                    Base64.getEncoder().encodeToString(photo.bytes),
                    photo.mimeType,
                )
            }
        }
    }
