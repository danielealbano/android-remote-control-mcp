package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Contacts
import com.danielealbano.androidremotecontrolmcp.data.model.CreatedContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact

/** `create_contact` and `delete_contact`. */
internal class ContactWriter(
    private val platform: ContactsPlatform,
    private val accounts: ContactAccounts,
    private val groups: ContactGroups,
) {
    /**
     * Creates the contact in its account with one batch: the raw contact, then its data rows and memberships by
     * back-reference. The provider adds the account's auto-add group itself, and the favorites group for a starred
     * contact, so neither is written; a favorites group in `group_ids` means starred. Android may merge the new raw
     * contact into an existing contact, whose id is then the one read back.
     */
    suspend fun create(
        request: NewContact,
        markStarted: () -> Boolean,
    ): CreatedContact {
        val account = accounts.resolve(request.accountId)
        if (!account.account.writable) contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ACCOUNT))
        val infos = groups.infos(request.groupIds)
        val memberships =
            request.groupIds
                .withIndex()
                .distinctBy { it.value }
                .map { (index, groupId) ->
                    groups.requireMembershipGroup(infos[groupId], account.key, "group_ids[$index]")
                }
        val joined = memberships.filterNot { it.favorites || it.autoAdd }
        val favorites = memberships.any { it.favorites }
        if (favorites && request.starred == false) {
            contactsFailure(ContactsError.Invalid("starred", "cannot be false with the favorites group in group_ids"))
        }
        // Last: a retry once the group is uploaded must not then fail on another check
        joined.forEach(groups::requireUploaded)
        val newContact = RawContactRef.Inserted(0)
        val writes =
            buildList {
                add(rawContactInsert(account.key, starred = favorites || request.starred == true))
                request.entries.forEach { add(dataInsert(newContact, ENTRY_SPECS.getValue(it.kind).write(it.fields))) }
                joined.forEach { add(dataInsert(newContact, membershipValues(it.groupId))) }
            }
        return platform.applyOnce(writes, markStarted) { ids ->
            val rawContactId = ids.firstOrNull()
            CreatedContact(rawContactId?.let { platform.readContactId(it) }, rawContactId)
        }
    }

    /** Deletes the whole contact, all its parts, as the stock Contacts app does. */
    suspend fun delete(
        contactId: Long,
        markStarted: () -> Boolean,
    ) {
        platform.rows(ContactsQuery.Contacts(contactId), listOf(Contacts._ID)).firstOrNull()
            ?: contactsFailure(ContactsError.NotFound(ContactsError.IdKind.CONTACT))
        val delete =
            ContactWrite(
                ContactWrite.Kind.DELETE,
                ContactWriteTarget.Table(ContactsQuery.Contacts(contactId)),
                expectedCount = 1,
            )
        platform.applyOnce(listOf(delete), markStarted) { }
    }
}
