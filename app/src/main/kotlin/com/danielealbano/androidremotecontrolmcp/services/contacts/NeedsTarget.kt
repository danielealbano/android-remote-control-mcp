package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperationVisitor

/**
 * Whether an operation writes to the target part: the add operations, `set_name`, `set_note` and `add_to_group` of a
 * group other than favorites (an unknown group needs none, it fails as `NotFound` when planned).
 */
internal class NeedsTarget(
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
