package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

/** A part of the contact being updated; [writable] is a writable account and no `DATA_SET`. */
internal class PartState(
    val rawContactId: Long,
    val key: AccountKey,
    val dataSet: String?,
    val accountId: String,
    val writable: Boolean,
)

/** A data row of the contact being updated; [groupId] is set for membership rows. */
internal class DataRowState(
    val rowId: Long,
    val rawContactId: Long,
    val mimeType: String?,
    val groupId: Long?,
)

/** What an update needs to know of the contact before planning its batch. */
internal class ContactUpdateState(
    val contactId: Long,
    val starred: Boolean,
    val parts: List<PartState>,
    val rows: Map<Long, DataRowState>,
    val readOnlyRowIds: Set<Long>,
    val groups: Map<Long, GroupInfo>,
) {
    /** The part with the lowest raw contact id, the one a new part is linked to. */
    val firstPart: PartState get() = parts.first()

    fun part(rawContactId: Long): PartState = parts.first { it.rawContactId == rawContactId }

    /** The [mimeType] rows of the part [rawContactId]. */
    fun rowsOf(
        rawContactId: Long,
        mimeType: String,
    ): List<DataRowState> = rows.values.filter { it.rawContactId == rawContactId && it.mimeType == mimeType }

    /** The membership rows of [groupId], on any part. */
    fun memberships(groupId: Long): List<DataRowState> =
        rows.values.filter { it.mimeType == GROUP_MEMBERSHIP_MIME && it.groupId == groupId }

    /** The group [groupId], unknown or deleted being `NotFound`. */
    fun group(groupId: Long): GroupInfo =
        groups[groupId]?.takeUnless { it.deleted }
            ?: contactsFailure(ContactsError.NotFound(ContactsError.IdKind.GROUP))
}

/**
 * Loads the contact [contactId]: its starred state, its non-deleted parts (a contact with none is `NotFound`), their
 * data rows, the read-only rows of its writable parts and the groups [groupIds]. `is_read_only` is never projected:
 * Android rejects it in projections, so read-only rows are found through a selection.
 */
internal suspend fun loadUpdateState(
    platform: ContactsPlatform,
    accounts: ContactAccounts,
    groups: ContactGroups,
    contactId: Long,
    groupIds: Collection<Long>,
): ContactUpdateState {
    val notFound = ContactsError.NotFound(ContactsError.IdKind.CONTACT)
    val contact =
        platform.rows(ContactsQuery.Contacts(contactId), listOf(Contacts._ID, Contacts.STARRED)).firstOrNull()
            ?: contactsFailure(notFound)
    val partRows =
        platform.rows(
            ContactsQuery.RawContacts,
            listOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts.DATA_SET),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0",
            listOf(contactId.toString()),
        )
    val described = accounts.describe(partRows.map { it.accountKey() })
    val parts =
        partRows
            .mapNotNull { row ->
                val account = described.getValue(row.accountKey())
                val dataSet = row.string(RawContacts.DATA_SET)
                row.long(RawContacts._ID)?.let {
                    PartState(it, row.accountKey(), dataSet, account.accountId, account.writable && dataSet == null)
                }
            }.sortedBy { it.rawContactId }
    if (parts.isEmpty()) contactsFailure(notFound)
    val rows =
        platform
            .rowsIn(
                ContactsQuery.Data,
                listOf(Data._ID, Data.RAW_CONTACT_ID, Data.MIMETYPE, GROUP_ROW_ID),
                Data.RAW_CONTACT_ID,
                parts.map { it.rawContactId },
            ).mapNotNull(::dataRowOf)
            .associateBy { it.rowId }
    return ContactUpdateState(
        contactId = contactId,
        starred = contact.flag(Contacts.STARRED),
        parts = parts,
        rows = rows,
        readOnlyRowIds = readOnlyRowIds(platform, parts.filter { it.writable }.map { it.rawContactId }),
        groups = groups.infos(groupIds),
    )
}

private fun dataRowOf(row: ContactRow): DataRowState? {
    val rowId = row.long(Data._ID)
    val rawContactId = row.long(Data.RAW_CONTACT_ID)
    val mimeType = row.string(Data.MIMETYPE)
    return if (rowId == null || rawContactId == null) {
        null
    } else {
        DataRowState(rowId, rawContactId, mimeType, row.long(GROUP_ROW_ID).takeIf { mimeType == GROUP_MEMBERSHIP_MIME })
    }
}

private suspend fun readOnlyRowIds(
    platform: ContactsPlatform,
    rawContactIds: List<Long>,
): Set<Long> =
    platform
        .rowsIn(
            ContactsQuery.Data,
            listOf(Data._ID),
            Data.RAW_CONTACT_ID,
            rawContactIds,
            RowFilter("${Data.IS_READ_ONLY}=1"),
        )
        .mapNotNullTo(HashSet()) { it.long(Data._ID) }
