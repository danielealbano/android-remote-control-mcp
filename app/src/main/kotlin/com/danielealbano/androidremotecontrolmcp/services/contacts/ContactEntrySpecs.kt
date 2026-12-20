package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.CommonDataKinds.BaseTypes
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Data
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind

/** The field every typed kind keeps its type name in, and the one holding a `custom` type's label. */
internal const val TYPE_FIELD = "type"
internal const val LABEL_FIELD = "label"
internal const val CUSTOM_TYPE = "custom"

/** Group membership rows: the group's id is in [GROUP_ROW_ID]. */
internal const val GROUP_MEMBERSHIP_MIME = GroupMembership.CONTENT_ITEM_TYPE
internal const val GROUP_ROW_ID = GroupMembership.GROUP_ROW_ID

// The IM kind's own table: the whole Im class is deprecated in the compile SDK, so none of its members is used
private const val IM_MIME = "vnd.android.cursor.item/im"
private const val IM_HANDLE = Data.DATA1
private const val IM_PROTOCOL = Data.DATA5
private const val IM_CUSTOM_PROTOCOL = Data.DATA6
private const val IM_PROTOCOL_CUSTOM = -1
private val IM_PROTOCOL_NAMES =
    listOf("aim", "msn", "yahoo", "skype", "qq", "google_talk", "icq", "jabber", "netmeeting")

// Every typed kind keeps its type in DATA2 and a custom type's label in DATA3 (CommonColumns TYPE and LABEL)
private const val TYPE_COLUMN = Data.DATA2
private const val LABEL_COLUMN = Data.DATA3

/** An entry field: its JSON name and the data column it is stored in. */
internal class EntryField(
    val name: String,
    val column: String,
)

/** A typed kind's type names (the lowercase `TYPE_*` names) and the [default] one; `custom` needs a label. */
internal class EntryTypes(
    private val codes: Map<String, Int>,
    val default: String?,
) {
    private val names = codes.entries.associate { (name, code) -> code to name }

    val allNames: Set<String> get() = codes.keys

    fun codeOf(name: String): Int? = codes[name]

    /** The name of [code], `type_<code>` when it has none, null for no type. */
    fun nameOf(code: Int?): String? = code?.let { names[it] ?: "type_$it" }
}

/** Fields a kind stores in a way of its own: reads them from a row and writes them as column values. */
internal interface EntryCodec {
    val columns: List<String>

    fun read(row: ContactRow): Map<String, String?>

    fun write(fields: Map<String, String>): Map<String, Any?>
}

/**
 * How an entry kind is stored: its MIME type, its input fields (also output), the fields only read ([outputOnly], set
 * by the provider), its [types] and its [codec] for fields stored in a way of their own.
 */
internal class EntrySpec(
    val kind: ContactEntryKind,
    val mimeType: String,
    val inputs: List<EntryField>,
    val outputOnly: List<EntryField> = emptyList(),
    val types: EntryTypes? = null,
    val codec: EntryCodec? = null,
) {
    /** Every data column the kind reads. */
    val columns: List<String> =
        buildList {
            (inputs + outputOnly).forEach { add(it.column) }
            if (types != null) addAll(listOf(TYPE_COLUMN, LABEL_COLUMN))
            codec?.let { addAll(it.columns) }
        }

    /** Its JSON fields read back from a data row. */
    fun read(row: ContactRow): Map<String, String?> {
        val fields = LinkedHashMap<String, String?>()
        (outputOnly + inputs).forEach { fields[it.name] = row.string(it.column) }
        types?.let { table ->
            fields[TYPE_FIELD] = table.nameOf(row.int(TYPE_COLUMN))
            fields[LABEL_FIELD] = row.string(LABEL_COLUMN)
        }
        codec?.let { fields.putAll(it.read(row)) }
        return fields
    }

    /** The column values of a new data row holding validated [fields] (the type defaults when not given). */
    fun write(fields: Map<String, String>): Map<String, Any?> {
        val values = LinkedHashMap<String, Any?>()
        values[Data.MIMETYPE] = mimeType
        inputs.forEach { field -> fields[field.name]?.let { values[field.column] = it } }
        types?.let { table ->
            (fields[TYPE_FIELD] ?: table.default)?.let { name -> values[TYPE_COLUMN] = table.codeOf(name) }
            fields[LABEL_FIELD]?.let { values[LABEL_COLUMN] = it }
        }
        codec?.let { values.putAll(it.write(fields)) }
        return values
    }
}

/** The IM protocol: free text on input (stored as the custom protocol), its documented name on output. */
private object ImProtocolCodec : EntryCodec {
    override val columns = listOf(IM_PROTOCOL, IM_CUSTOM_PROTOCOL)

    override fun read(row: ContactRow): Map<String, String?> {
        val protocol = row.int(IM_PROTOCOL)
        val name =
            when {
                protocol == null -> null
                protocol == IM_PROTOCOL_CUSTOM -> row.string(IM_CUSTOM_PROTOCOL)
                else -> IM_PROTOCOL_NAMES.getOrNull(protocol) ?: "protocol_$protocol"
            }
        return mapOf("protocol" to name)
    }

    override fun write(fields: Map<String, String>): Map<String, Any?> =
        mapOf(IM_PROTOCOL to IM_PROTOCOL_CUSTOM, IM_CUSTOM_PROTOCOL to fields["protocol"])
}

private fun fields(vararg pairs: Pair<String, String>) = pairs.map { (name, column) -> EntryField(name, column) }

private fun types(
    default: String?,
    vararg pairs: Pair<String, Int>,
) = EntryTypes(mapOf(CUSTOM_TYPE to BaseTypes.TYPE_CUSTOM) + pairs, default)

/** Every entry kind the tools handle, by kind. */
internal val ENTRY_SPECS: Map<ContactEntryKind, EntrySpec> =
    listOf(
        EntrySpec(
            ContactEntryKind.NAME,
            StructuredName.CONTENT_ITEM_TYPE,
            fields(
                "given" to StructuredName.GIVEN_NAME,
                "middle" to StructuredName.MIDDLE_NAME,
                "family" to StructuredName.FAMILY_NAME,
                "prefix" to StructuredName.PREFIX,
                "suffix" to StructuredName.SUFFIX,
            ),
            outputOnly = fields("display" to StructuredName.DISPLAY_NAME),
        ),
        EntrySpec(ContactEntryKind.NICKNAME, Nickname.CONTENT_ITEM_TYPE, fields("name" to Nickname.NAME)),
        EntrySpec(
            ContactEntryKind.PHONE,
            Phone.CONTENT_ITEM_TYPE,
            fields("number" to Phone.NUMBER),
            outputOnly = fields("normalized" to Phone.NORMALIZED_NUMBER),
            types =
                types(
                    "mobile",
                    "home" to Phone.TYPE_HOME,
                    "mobile" to Phone.TYPE_MOBILE,
                    "work" to Phone.TYPE_WORK,
                    "fax_work" to Phone.TYPE_FAX_WORK,
                    "fax_home" to Phone.TYPE_FAX_HOME,
                    "pager" to Phone.TYPE_PAGER,
                    "other" to Phone.TYPE_OTHER,
                    "callback" to Phone.TYPE_CALLBACK,
                    "car" to Phone.TYPE_CAR,
                    "company_main" to Phone.TYPE_COMPANY_MAIN,
                    "isdn" to Phone.TYPE_ISDN,
                    "main" to Phone.TYPE_MAIN,
                    "other_fax" to Phone.TYPE_OTHER_FAX,
                    "radio" to Phone.TYPE_RADIO,
                    "telex" to Phone.TYPE_TELEX,
                    "tty_tdd" to Phone.TYPE_TTY_TDD,
                    "work_mobile" to Phone.TYPE_WORK_MOBILE,
                    "work_pager" to Phone.TYPE_WORK_PAGER,
                    "assistant" to Phone.TYPE_ASSISTANT,
                    "mms" to Phone.TYPE_MMS,
                ),
        ),
        EntrySpec(
            ContactEntryKind.EMAIL,
            Email.CONTENT_ITEM_TYPE,
            fields("address" to Email.ADDRESS),
            types =
                types(
                    "home",
                    "home" to Email.TYPE_HOME,
                    "work" to Email.TYPE_WORK,
                    "other" to Email.TYPE_OTHER,
                    "mobile" to Email.TYPE_MOBILE,
                ),
        ),
        EntrySpec(
            ContactEntryKind.ADDRESS,
            StructuredPostal.CONTENT_ITEM_TYPE,
            fields(
                "street" to StructuredPostal.STREET,
                "pobox" to StructuredPostal.POBOX,
                "neighborhood" to StructuredPostal.NEIGHBORHOOD,
                "city" to StructuredPostal.CITY,
                "region" to StructuredPostal.REGION,
                "postcode" to StructuredPostal.POSTCODE,
                "country" to StructuredPostal.COUNTRY,
            ),
            outputOnly = fields("formatted" to StructuredPostal.FORMATTED_ADDRESS),
            types =
                types(
                    "home",
                    "home" to StructuredPostal.TYPE_HOME,
                    "work" to StructuredPostal.TYPE_WORK,
                    "other" to StructuredPostal.TYPE_OTHER,
                ),
        ),
        EntrySpec(
            ContactEntryKind.ORGANIZATION,
            Organization.CONTENT_ITEM_TYPE,
            fields(
                "company" to Organization.COMPANY,
                "title" to Organization.TITLE,
                "department" to Organization.DEPARTMENT,
            ),
        ),
        EntrySpec(
            ContactEntryKind.EVENT,
            Event.CONTENT_ITEM_TYPE,
            fields("date" to Event.START_DATE),
            types =
                types(
                    "other",
                    "anniversary" to Event.TYPE_ANNIVERSARY,
                    "other" to Event.TYPE_OTHER,
                    "birthday" to Event.TYPE_BIRTHDAY,
                ),
        ),
        EntrySpec(
            ContactEntryKind.WEBSITE,
            Website.CONTENT_ITEM_TYPE,
            fields("url" to Website.URL),
            types =
                types(
                    "other",
                    "homepage" to Website.TYPE_HOMEPAGE,
                    "blog" to Website.TYPE_BLOG,
                    "profile" to Website.TYPE_PROFILE,
                    "home" to Website.TYPE_HOME,
                    "work" to Website.TYPE_WORK,
                    "ftp" to Website.TYPE_FTP,
                    "other" to Website.TYPE_OTHER,
                ),
        ),
        EntrySpec(ContactEntryKind.IM, IM_MIME, fields("handle" to IM_HANDLE), codec = ImProtocolCodec),
        EntrySpec(
            ContactEntryKind.RELATION,
            Relation.CONTENT_ITEM_TYPE,
            fields("name" to Relation.NAME),
            types =
                types(
                    null,
                    "assistant" to Relation.TYPE_ASSISTANT,
                    "brother" to Relation.TYPE_BROTHER,
                    "child" to Relation.TYPE_CHILD,
                    "domestic_partner" to Relation.TYPE_DOMESTIC_PARTNER,
                    "father" to Relation.TYPE_FATHER,
                    "friend" to Relation.TYPE_FRIEND,
                    "manager" to Relation.TYPE_MANAGER,
                    "mother" to Relation.TYPE_MOTHER,
                    "parent" to Relation.TYPE_PARENT,
                    "partner" to Relation.TYPE_PARTNER,
                    "referred_by" to Relation.TYPE_REFERRED_BY,
                    "relative" to Relation.TYPE_RELATIVE,
                    "sister" to Relation.TYPE_SISTER,
                    "spouse" to Relation.TYPE_SPOUSE,
                ),
        ),
        EntrySpec(ContactEntryKind.NOTE, Note.CONTENT_ITEM_TYPE, fields("text" to Note.NOTE)),
    ).associateBy { it.kind }

/** The entry kinds by MIME type, for reading data rows. */
internal val ENTRY_SPECS_BY_MIME: Map<String, EntrySpec> = ENTRY_SPECS.values.associateBy { it.mimeType }

/** Every data column an entry kind reads, for one projection. */
internal val ENTRY_DATA_COLUMNS: List<String> = ENTRY_SPECS.values.flatMap { it.columns }.distinct()

/** The kinds `remove_entry` removes: every entry kind but the name (groups are not entries). */
internal val REMOVABLE_MIME_TYPES: Set<String> =
    ENTRY_SPECS.values.filter { it.kind != ContactEntryKind.NAME }.mapTo(HashSet()) { it.mimeType }
