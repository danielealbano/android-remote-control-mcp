package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import android.provider.ContactsContract.RawContactsEntity
import com.danielealbano.androidremotecontrolmcp.data.model.ContactDetail
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroupRef
import com.danielealbano.androidremotecontrolmcp.data.model.ContactPart
import com.danielealbano.androidremotecontrolmcp.data.model.ContactPhoto

private val CONTACT_COLUMNS =
    listOf(Contacts._ID, Contacts.DISPLAY_NAME, Contacts.DISPLAY_NAME_SOURCE, Contacts.STARRED)
private val ENTITY_COLUMNS =
    listOf(
        RawContacts._ID,
        RawContacts.ACCOUNT_TYPE,
        RawContacts.ACCOUNT_NAME,
        RawContacts.DATA_SET,
        RawContactsEntity.DATA_ID,
        RawContactsEntity.MIMETYPE,
    ) + (ENTRY_DATA_COLUMNS + GROUP_ROW_ID).distinct()
private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

/** `get_contact`: a contact's non-deleted parts with their entries and groups, and its photo when asked for. */
internal class ContactReader(
    private val platform: ContactsPlatform,
    private val accounts: ContactAccounts,
) {
    suspend fun read(
        contactId: Long,
        includePhoto: Boolean,
    ): ContactDetail {
        val contact =
            platform.rows(ContactsQuery.Contacts(contactId), CONTACT_COLUMNS).firstOrNull()
                ?: contactsFailure(ContactsError.NotFound(ContactsError.IdKind.CONTACT))
        val rows =
            platform.rows(
                ContactsQuery.RawContactsEntity,
                ENTITY_COLUMNS,
                "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0",
                listOf(contactId.toString()),
            )
        return ContactDetail(
            contactId = contactId,
            displayName = contact.string(Contacts.DISPLAY_NAME),
            displayNameSource = contact.int(Contacts.DISPLAY_NAME_SOURCE) ?: 0,
            starred = contact.flag(Contacts.STARRED),
            parts = partsOf(rows),
            photo = if (includePhoto) platform.openPhoto(contactId)?.let(::photoOf) else null,
        )
    }

    private suspend fun partsOf(rows: List<ContactRow>): List<ContactPart> {
        val byPart = rows.groupBy { it.long(RawContacts._ID) ?: 0L }.toSortedMap()
        val described = accounts.describe(byPart.values.map { it.first().accountKey() })
        val titles = groupTitles(rows.filter { it.string(RawContactsEntity.MIMETYPE) == GROUP_MEMBERSHIP_MIME })
        return byPart.map { (rawContactId, partRows) ->
            val first = partRows.first()
            val account = described.getValue(first.accountKey())
            val dataRows =
                partRows
                    .filter { it.long(RawContactsEntity.DATA_ID) != null }
                    .sortedBy { it.long(RawContactsEntity.DATA_ID) }
            ContactPart(
                rawContactId = rawContactId,
                accountId = account.accountId,
                writable = account.writable && first.string(RawContacts.DATA_SET) == null,
                entries = entriesOf(dataRows),
                groups =
                    dataRows
                        .filter { it.string(RawContactsEntity.MIMETYPE) == GROUP_MEMBERSHIP_MIME }
                        .mapNotNull { row -> row.long(GROUP_ROW_ID)?.let { ContactGroupRef(it, titles[it]) } },
            )
        }
    }

    /** The entries of a part's data rows (sorted by id): only the first name and note, and no other row kind. */
    private fun entriesOf(dataRows: List<ContactRow>): List<ContactEntry> {
        val entries =
            dataRows.mapNotNull { row ->
                ENTRY_SPECS_BY_MIME[row.string(RawContactsEntity.MIMETYPE)]?.let { spec ->
                    ContactEntry(spec.kind, row.long(RawContactsEntity.DATA_ID) ?: 0L, spec.read(row))
                }
            }
        val singles = entries.filter { it.kind.single }.distinctBy { it.kind }
        return entries.filter { !it.kind.single || it in singles }
    }

    private suspend fun groupTitles(membershipRows: List<ContactRow>): Map<Long, String?> {
        val groupIds = membershipRows.mapNotNull { it.long(GROUP_ROW_ID) }
        if (groupIds.isEmpty()) return emptyMap()
        return platform
            .rowsIn(ContactsQuery.Groups, listOf(Groups._ID, Groups.TITLE), Groups._ID, groupIds)
            .mapNotNull { row -> row.long(Groups._ID)?.let { it to row.string(Groups.TITLE) } }
            .toMap()
    }

    /** The photo when its first bytes say JPEG or PNG; any other format is no photo. */
    private fun photoOf(bytes: ByteArray): ContactPhoto? =
        when {
            bytes.startsWith(JPEG_MAGIC) -> ContactPhoto(bytes, "image/jpeg")
            bytes.startsWith(PNG_MAGIC) -> ContactPhoto(bytes, "image/png")
            else -> null
        }

    private fun ByteArray.startsWith(magic: ByteArray): Boolean =
        size >= magic.size &&
            magic.indices.all { this[it] == magic[it] }
}
