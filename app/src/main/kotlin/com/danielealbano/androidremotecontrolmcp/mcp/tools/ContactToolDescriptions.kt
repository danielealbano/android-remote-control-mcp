package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind

internal object ContactToolNames {
    const val LIST_ACCOUNTS = "list_contact_accounts"
    const val SEARCH = "search_contacts"
    const val GET = "get_contact"
    const val CREATE = "create_contact"
    const val UPDATE = "update_contact"
    const val DELETE = "delete_contact"
    const val LIST_GROUPS = "list_contact_groups"
    const val CREATE_GROUP = "create_contact_group"
    const val RENAME_GROUP = "rename_contact_group"
    const val DELETE_GROUP = "delete_contact_group"
}

/** Every write tool says how to pass values (R8). */
internal const val CONTACT_CLEAR_TEXT_SENTENCE =
    "Values must be in clear text, or placeholders seen earlier in this session."

/** The deletes' `confirm` (R5). */
internal const val CONTACT_CONFIRM_SENTENCE =
    "confirm: set it to true ONLY when the user has explicitly approved this deletion."

/** The longest `idempotency_key` the keyed tools accept (R6). */
internal const val CONTACT_KEY_MAX_LENGTH = 200

/** The keyed tools' `idempotency_key` (R6). */
internal const val CONTACT_KEY_SENTENCE =
    "idempotency_key: a unique value the agent makes up for each change (for example a UUID), reused only to retry " +
        "the same call."

/** `create_contact` may land in an existing contact. */
internal const val CONTACT_MERGE_SENTENCE =
    "Android may merge the new contact with an existing one, so contact_id can be an existing contact."

/** `list_contact_groups` counts rows, not contacts. */
internal const val CONTACT_MEMBER_COUNT_SENTENCE = "member_count counts membership rows, not contacts."

/** `update_contact`'s target part rule. */
internal const val CONTACT_TARGET_PART_SENTENCE =
    "The add operations, set_name, set_note and add_to_group write to one part: with account_id (a writable " +
        "account), the contact's part in that account, or a new part created there and linked to the contact; " +
        "without account_id, the contact's only writable part (with none, or several, account_id is required)."

/** The descriptions of the contacts tools; `prefix` is the tool name prefix. */
internal object ContactToolDescriptions {
    fun listAccounts(): String =
        "Lists the contacts accounts on the device: account_id (how the other contacts tools name an account), " +
            "account_type, account_name, local (the device's own account) and writable (whether the contacts tools " +
            "can change contacts and groups in it). Accounts of other apps (messaging apps, the SIM) are read-only."

    fun search(): String =
        "Finds contacts whose name, nickname, e-mail address, phone number, organization, address, note or IM " +
            "handle matches 'query' (missing or blank: everyone), sorted by name. Returns contact_id, display_name, " +
            "starred, phones (number, normalized, type) and emails (address, type) of each, then total, offset and " +
            "has_more for paging: 'limit' 1 to 200 (default 50), 'offset' from 0. With Privacy Mode on, only names, " +
            "nicknames, e-mail addresses and phone numbers are matched."

    fun get(prefix: String): String =
        "Returns a contact with all its parts. Each part (raw_contact_id) is one account's copy of the contact, with " +
            "account_id, writable, its name and note (objects, null when absent), and its nicknames, phones, emails, " +
            "addresses, organizations, events, websites, ims, relations and groups (arrays). Every entry but the " +
            "name has an entry_id for ${prefix}${ContactToolNames.UPDATE}'s remove_entry. 'include_photo': true " +
            "adds the contact's photo as an image (photo: \"attached\", or null when it has none)."

    fun create(prefix: String): String =
        "Creates a contact in 'account_id' (a writable account of ${prefix}${ContactToolNames.LIST_ACCOUNTS}), " +
            "with at least one name field, phone or e-mail address. ${entries()} 'starred' stars it; 'group_ids' " +
            "are groups of that account (${prefix}${ContactToolNames.LIST_GROUPS}), the favorites group meaning " +
            "starred. $CONTACT_MERGE_SENTENCE Returns contact_id and raw_contact_id. $CONTACT_CLEAR_TEXT_SENTENCE " +
            CONTACT_KEY_SENTENCE

    fun update(prefix: String): String =
        "Changes a contact with 'operations', applied together or not at all. Each operation has its kind in 'op' " +
            "and its fields beside it: add_phone, add_email, add_address, add_nickname, add_organization, " +
            "add_event, add_website, add_im and add_relation (the fields of that entry); remove_entry (entry_id, " +
            "from ${prefix}${ContactToolNames.GET}); set_name (the name fields, replacing the name); set_note " +
            "(text, replacing the note; empty removes it); set_starred (starred); add_to_group and " +
            "remove_from_group (group_id). set_starred, and joining or leaving the favorites group, star or unstar " +
            "the whole contact. $CONTACT_TARGET_PART_SENTENCE ${entries()} Returns contact_id, raw_contact_id (the " +
            "part written to) and added_entry_ids (one per add operation, in order). $CONTACT_CLEAR_TEXT_SENTENCE " +
            CONTACT_KEY_SENTENCE

    fun delete(): String =
        "Deletes the whole contact, all its parts, as the Contacts app does. $CONTACT_CONFIRM_SENTENCE " +
            CONTACT_CLEAR_TEXT_SENTENCE

    fun listGroups(): String =
        "Lists the contact groups (labels) not deleted, of 'account_id' only when given: group_id, account_id, " +
            "title, system (a group the user cannot rename or delete) and member_count. $CONTACT_MEMBER_COUNT_SENTENCE"

    fun createGroup(prefix: String): String =
        "Creates a contact group (label) titled 'title' in 'account_id' (a writable account of " +
            "${prefix}${ContactToolNames.LIST_ACCOUNTS}). Returns group_id. In a Google account, contacts can join " +
            "it once Google has it, usually within a minute. $CONTACT_CLEAR_TEXT_SENTENCE $CONTACT_KEY_SENTENCE"

    fun renameGroup(): String =
        "Renames a contact group that is not a system group. Returns group_id. " +
            CONTACT_CLEAR_TEXT_SENTENCE

    fun deleteGroup(): String =
        "Deletes a contact group that is not a system group: the label goes, its contacts stay. " +
            "$CONTACT_CONFIRM_SENTENCE $CONTACT_CLEAR_TEXT_SENTENCE"

    /** The entry kinds, their fields and type names. */
    private fun entries(): String =
        "Entries: " +
            ContactEntryKind.entries.joinToString("; ") { kind ->
                val types = ContactEntryParams.typesOf(kind)
                val typeText = if (types.isEmpty()) "" else ", type one of ${types.joinToString("|")}"
                "${kind.key} {${ContactEntryParams.fieldsOf(kind).joinToString(", ")}$typeText}"
            } + ". A custom type needs a label; event dates are YYYY-MM-DD or --MM-DD."
}
