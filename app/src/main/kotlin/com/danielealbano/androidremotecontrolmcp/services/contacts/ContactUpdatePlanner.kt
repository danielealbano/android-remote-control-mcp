package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperationVisitor
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact

/**
 * `update_contact`: validates the operations against the contact, resolves the target part when an operation needs
 * one, and applies everything as one batch.
 *
 * Target part: with `account_id` (a writable account) the contact's lowest-id part in it with no `DATA_SET`, else a
 * new part created in it and kept together with the contact's first part; without `account_id` the contact's only
 * writable part (none, or several, is `Invalid`).
 */
internal class ContactUpdatePlanner(
    private val platform: ContactsPlatform,
    private val accounts: ContactAccounts,
    private val groups: ContactGroups,
) {
    suspend fun update(
        contactId: Long,
        accountId: String?,
        operations: List<ContactOperation>,
        markStarted: () -> Boolean,
    ): UpdatedContact {
        val groupIds = operations.mapNotNull { it.accept(GroupIdOf) }
        val state = loadUpdateState(platform, accounts, groups, contactId, groupIds)
        val target = if (operations.any { it.accept(NeedsTarget(state)) }) resolveTarget(state, accountId) else null
        val writes = ContactUpdateWrites(state)
        val planner = ContactUpdateOperations(state, target, groups, writes)
        operations.forEachIndexed(planner::plan)
        val batch = writes.assemble(target, planner.starred)
        return platform.applyOnce(batch.writes, markStarted) { ids ->
            val rawContactId =
                when (target) {
                    is UpdateTarget.Existing -> target.part.rawContactId
                    is UpdateTarget.New -> batch.newPartIndex?.let { ids.getOrNull(it) }
                    null -> null
                }
            UpdatedContact(
                contactId = platform.readContactId(rawContactId ?: state.firstPart.rawContactId),
                rawContactId = rawContactId,
                addedEntryIds = batch.addedIndexes.mapNotNull { ids.getOrNull(it) },
            )
        }
    }

    private suspend fun resolveTarget(
        state: ContactUpdateState,
        accountId: String?,
    ): UpdateTarget {
        if (accountId != null) {
            val account = accounts.resolve(accountId)
            if (!account.account.writable) contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ACCOUNT))
            val part = state.parts.firstOrNull { it.key == account.key && it.dataSet == null }
            return part?.let { UpdateTarget.Existing(it) } ?: UpdateTarget.New(account.key)
        }
        val writable = state.parts.filter { it.writable }
        return when (writable.size) {
            1 -> {
                UpdateTarget.Existing(writable.single())
            }

            0 -> {
                contactsFailure(ContactsError.Invalid("account_id", "required to add a part to this contact"))
            }

            else -> {
                val ids = writable.map { it.accountId }.distinct().joinToString(", ")
                contactsFailure(ContactsError.Invalid("account_id", "required, the contact has writable parts in $ids"))
            }
        }
    }
}

/** The group a membership operation names, null for the other operations. */
private object GroupIdOf : ContactOperationVisitor<Long?> {
    override fun addEntry(operation: ContactOperation.AddEntry): Long? = null

    override fun removeEntry(operation: ContactOperation.RemoveEntry): Long? = null

    override fun setName(operation: ContactOperation.SetName): Long? = null

    override fun setNote(operation: ContactOperation.SetNote): Long? = null

    override fun setStarred(operation: ContactOperation.SetStarred): Long? = null

    override fun addToGroup(operation: ContactOperation.AddToGroup): Long = operation.groupId

    override fun removeFromGroup(operation: ContactOperation.RemoveFromGroup): Long = operation.groupId
}

/**
 * Whether an operation writes to the target part: the add operations, `set_name`, `set_note` and `add_to_group` of a
 * group other than favorites (an unknown group needs none, it fails as `NotFound` when planned).
 */
private class NeedsTarget(
    private val state: ContactUpdateState,
) : ContactOperationVisitor<Boolean> {
    override fun addEntry(operation: ContactOperation.AddEntry) = true

    override fun removeEntry(operation: ContactOperation.RemoveEntry) = false

    override fun setName(operation: ContactOperation.SetName) = true

    override fun setNote(operation: ContactOperation.SetNote) = true

    override fun setStarred(operation: ContactOperation.SetStarred) = false

    override fun addToGroup(operation: ContactOperation.AddToGroup) =
        state.groups[operation.groupId]?.let { !it.deleted && !it.favorites } == true

    override fun removeFromGroup(operation: ContactOperation.RemoveFromGroup) = false
}
