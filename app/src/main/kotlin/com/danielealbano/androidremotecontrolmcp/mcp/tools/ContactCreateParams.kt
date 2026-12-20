package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewEntry
import com.danielealbano.androidremotecontrolmcp.services.contacts.CUSTOM_TYPE
import com.danielealbano.androidremotecontrolmcp.services.contacts.ENTRY_SPECS
import com.danielealbano.androidremotecontrolmcp.services.contacts.LABEL_FIELD
import com.danielealbano.androidremotecontrolmcp.services.contacts.TYPE_FIELD
import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay

private const val PROTOCOL_FIELD = "protocol"
private const val DATE_FIELD = "date"

/** What an entry kind requires: every one of [required], and at least one of [anyOf]. */
private class EntryRule(
    val required: List<String> = emptyList(),
    val anyOf: List<String> = emptyList(),
)

private val NAME_FIELDS = listOf("given", "middle", "family", "prefix", "suffix")

private val ENTRY_RULES: Map<ContactEntryKind, EntryRule> =
    mapOf(
        ContactEntryKind.NAME to EntryRule(anyOf = NAME_FIELDS),
        ContactEntryKind.NICKNAME to EntryRule(required = listOf("name")),
        ContactEntryKind.PHONE to EntryRule(required = listOf("number")),
        ContactEntryKind.EMAIL to EntryRule(required = listOf("address")),
        ContactEntryKind.ADDRESS to
            EntryRule(anyOf = listOf("street", "pobox", "neighborhood", "city", "region", "postcode", "country")),
        ContactEntryKind.ORGANIZATION to EntryRule(anyOf = listOf("company", "title", "department")),
        ContactEntryKind.EVENT to EntryRule(required = listOf(DATE_FIELD)),
        ContactEntryKind.WEBSITE to EntryRule(required = listOf("url")),
        ContactEntryKind.IM to EntryRule(required = listOf("handle", PROTOCOL_FIELD)),
        ContactEntryKind.RELATION to EntryRule(required = listOf("name", TYPE_FIELD)),
        ContactEntryKind.NOTE to EntryRule(required = listOf("text")),
    )

/** Parses the entries of the contacts tools: the entry table's fields, type names and dates. */
internal object ContactEntryParams {
    /** The fields an entry of [kind] accepts. */
    fun fieldsOf(kind: ContactEntryKind): List<String> {
        val spec = ENTRY_SPECS.getValue(kind)
        val typed = if (spec.types != null) listOf(TYPE_FIELD, LABEL_FIELD) else emptyList()
        val protocol = if (kind == ContactEntryKind.IM) listOf(PROTOCOL_FIELD) else emptyList()
        return spec.inputs.map { it.name } + typed + protocol
    }

    /** The type names of [kind], empty for a kind without types. */
    fun typesOf(kind: ContactEntryKind): Set<String> =
        ENTRY_SPECS
            .getValue(kind)
            .types
            ?.allNames
            .orEmpty()

    /** An entry of [kind] read from [reader], whose fields sit at its top level (other keys are ignored). */
    fun parse(
        kind: ContactEntryKind,
        reader: ContactArgumentReader,
    ): NewEntry {
        val rule = ENTRY_RULES.getValue(kind)
        val fields = fieldsOf(kind).mapNotNull { name -> reader.optionalString(name)?.let { name to it } }.toMap()
        rule.required.forEach { name ->
            if (fields[name].isNullOrBlank()) ContactArgumentReader.invalid(reader.pathOf(name), "required")
        }
        if (rule.anyOf.isNotEmpty() && rule.anyOf.all { fields[it].isNullOrBlank() }) {
            ContactArgumentReader.invalid(reader.pathOf(rule.anyOf.joinToString("|")), "at least one is required")
        }
        fields[TYPE_FIELD]?.let { type ->
            if (type !in typesOf(kind)) ContactArgumentReader.invalid(reader.pathOf(TYPE_FIELD), "unknown type")
            if (type == CUSTOM_TYPE && fields[LABEL_FIELD].isNullOrBlank()) {
                ContactArgumentReader.invalid(reader.pathOf(LABEL_FIELD), "required when type is custom")
            }
        }
        fields[DATE_FIELD]?.let { date ->
            if (!isEventDate(date)) ContactArgumentReader.invalid(reader.pathOf(DATE_FIELD), DATE_RULE)
        }
        return NewEntry(kind, fields)
    }

    private const val DATE_RULE = "expected YYYY-MM-DD or --MM-DD"

    private fun isEventDate(date: String): Boolean =
        try {
            if (date.startsWith("--")) MonthDay.parse(date) else LocalDate.parse(date)
            Regex("""\d{4}-\d{2}-\d{2}|--\d{2}-\d{2}""").matches(date)
        } catch (_: DateTimeException) {
            false
        }
}

/** Parses `create_contact`'s arguments into a [NewContact]. */
internal object ContactCreateParams {
    fun parse(arguments: ContactArgumentReader): NewContact {
        val entries =
            ContactEntryKind.entries.flatMap { kind ->
                if (kind.single) {
                    listOfNotNull(arguments.optionalObject(kind.key)?.let { ContactEntryParams.parse(kind, it) })
                } else {
                    arguments.optionalObjects(kind.key).map { ContactEntryParams.parse(kind, it) }
                }
            }
        val identifying = setOf(ContactEntryKind.NAME, ContactEntryKind.PHONE, ContactEntryKind.EMAIL)
        if (entries.none { it.kind in identifying }) {
            ContactArgumentReader.invalid("name|phones|emails", "at least one is required")
        }
        return NewContact(
            accountId = arguments.requireString("account_id"),
            entries = entries,
            starred = arguments.optionalBoolean("starred"),
            groupIds = arguments.optionalIds("group_ids"),
        )
    }
}
