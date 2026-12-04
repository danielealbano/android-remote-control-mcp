package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import com.danielealbano.androidremotecontrolmcp.data.model.ContactDetail
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroup
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.CreatedContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact

/**
 * The phone's contacts as the contacts tools read and change them. Every call returns a [Result] whose failure is a
 * [ContactsError]. The calls that write for a keyed tool take its `markStarted` (see
 * [com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore]), called right before the provider call: when it
 * returns false the call writes nothing and is cancelled.
 */
interface ContactsManager {
    suspend fun listAccounts(): Result<List<ContactAccount>>

    /** Contacts matching [query] (everyone when blank), by sort key; [privacyFilter] keeps clear-value matches only. */
    suspend fun search(
        query: String?,
        limit: Int,
        offset: Int,
        privacyFilter: Boolean,
    ): Result<ContactSearchPage>

    suspend fun getContact(
        contactId: Long,
        includePhoto: Boolean,
    ): Result<ContactDetail>

    suspend fun createContact(
        request: NewContact,
        markStarted: () -> Boolean,
    ): Result<CreatedContact>

    suspend fun updateContact(
        contactId: Long,
        accountId: String?,
        operations: List<ContactOperation>,
        markStarted: () -> Boolean,
    ): Result<UpdatedContact>

    suspend fun deleteContact(contactId: Long): Result<Unit>

    suspend fun listGroups(accountId: String?): Result<List<ContactGroup>>

    /** The new group's id, null when the provider did not report it. */
    suspend fun createGroup(
        accountId: String,
        title: String,
        markStarted: () -> Boolean,
    ): Result<Long?>

    suspend fun renameGroup(
        groupId: Long,
        title: String,
    ): Result<Unit>

    suspend fun deleteGroup(groupId: Long): Result<Unit>

    /** The contact [number] belongs to, or null when none does. */
    suspend fun findByNumber(number: String): Result<ContactMatch?>
}
