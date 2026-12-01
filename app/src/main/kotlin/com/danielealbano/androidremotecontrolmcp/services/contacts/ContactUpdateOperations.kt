package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperationVisitor

/**
 * Plans each `update_contact` operation, in order, into [writes]. A second `set_name`, `set_note` or starring (a
 * favorites group is starring), an entry removed twice, a group used by two membership operations, or the removal of
 * a note row of the part `set_note` replaces, is `repeats an earlier operation`.
 */
internal class ContactUpdateOperations(
    private val state: ContactUpdateState,
    private val target: UpdateTarget?,
    private val groups: ContactGroups,
    private val writes: ContactUpdateWrites,
) : ContactOperationVisitor<Unit> {
    /** The starring asked for, null when none. */
    var starred: Boolean? = null
        private set

    /** The groups a membership row is written for, to check once every operation is planned. */
    val joinedGroups: List<GroupInfo> get() = _joinedGroups

    private val _joinedGroups = mutableListOf<GroupInfo>()

    private var index = 0
    private var nameSet = false
    private var noteSet = false
    private val removedEntryIds = HashSet<Long>()
    private val notesRemovedFromParts = HashSet<Long>()
    private val usedGroupIds = HashSet<Long>()

    /** Plans [operation], the [operationIndex]th one. */
    fun plan(
        operationIndex: Int,
        operation: ContactOperation,
    ) {
        index = operationIndex
        operation.accept(this)
    }

    override fun addEntry(operation: ContactOperation.AddEntry) {
        val spec = ENTRY_SPECS.getValue(operation.entry.kind)
        writes.insert(requireTarget(), spec.write(operation.entry.fields), added = true)
    }

    override fun removeEntry(operation: ContactOperation.RemoveEntry) {
        if (!removedEntryIds.add(operation.entryId)) repeats()
        val row = state.rows[operation.entryId] ?: contactsFailure(ContactsError.NotFound(ContactsError.IdKind.ENTRY))
        if (row.mimeType !in REMOVABLE_MIME_TYPES) {
            contactsFailure(ContactsError.Invalid("operations[$index].entry_id", "not a removable entry"))
        }
        if (!state.part(row.rawContactId).writable || row.rowId in state.readOnlyRowIds) {
            contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ENTRY))
        }
        if (row.mimeType == Note.CONTENT_ITEM_TYPE) {
            if (noteSet && (target as? UpdateTarget.Existing)?.part?.rawContactId == row.rawContactId) repeats()
            notesRemovedFromParts += row.rawContactId
        }
        writes.delete(row)
    }

    override fun setName(operation: ContactOperation.SetName) {
        if (nameSet) repeats()
        nameSet = true
        val part = requireTarget()
        writes.deleteAll(part, StructuredName.CONTENT_ITEM_TYPE, ContactsError.ReadOnlyKind.NAME)
        writes.insert(part, ENTRY_SPECS.getValue(ContactEntryKind.NAME).write(operation.name.fields))
    }

    override fun setNote(operation: ContactOperation.SetNote) {
        if (noteSet) repeats()
        noteSet = true
        val part = requireTarget()
        if (part is UpdateTarget.Existing && part.part.rawContactId in notesRemovedFromParts) repeats()
        writes.deleteAll(part, Note.CONTENT_ITEM_TYPE, ContactsError.ReadOnlyKind.NOTE)
        if (operation.text.isNotEmpty()) {
            writes.insert(part, ENTRY_SPECS.getValue(ContactEntryKind.NOTE).write(mapOf("text" to operation.text)))
        }
    }

    override fun setStarred(operation: ContactOperation.SetStarred) = star(operation.starred)

    /**
     * Joins the target part to the group; already a member, or the provider adding it to a new part, is a no-op. A
     * joined group goes to [joinedGroups].
     */
    override fun addToGroup(operation: ContactOperation.AddToGroup) {
        if (!usedGroupIds.add(operation.groupId)) repeats()
        val group = state.group(operation.groupId)
        if (group.favorites) {
            star(true)
        } else {
            val part = requireTarget()
            groups.requireMembershipGroup(group, part.key, "operations[$index].group_id")
            val providerAdds = part is UpdateTarget.New && group.autoAdd
            if (state.memberships(group.groupId).isEmpty() && !providerAdds) {
                _joinedGroups += group
                writes.insert(part, membershipValues(group.groupId))
            }
        }
    }

    /**
     * Leaves the group from every writable part holding it; not a member is a no-op, and a read-only membership
     * refuses the update.
     */
    override fun removeFromGroup(operation: ContactOperation.RemoveFromGroup) {
        if (!usedGroupIds.add(operation.groupId)) repeats()
        val group = state.group(operation.groupId)
        if (group.favorites) {
            star(false)
        } else {
            val rows = state.memberships(group.groupId).filter { state.part(it.rawContactId).writable }
            if (rows.any { it.rowId in state.readOnlyRowIds }) {
                contactsFailure(ContactsError.ReadOnly(ContactsError.ReadOnlyKind.MEMBERSHIP))
            }
            rows.forEach(writes::delete)
        }
    }

    private fun star(value: Boolean) {
        if (starred != null) repeats()
        starred = value
    }

    private fun requireTarget(): UpdateTarget =
        checkNotNull(target) {
            "No target part was resolved for operation $index"
        }

    private fun repeats(): Nothing =
        contactsFailure(
            ContactsError.Invalid("operations[$index]", "repeats an earlier operation"),
        )
}
