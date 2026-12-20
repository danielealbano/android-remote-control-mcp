package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperationVisitor

/** The group a membership operation names, null for the other operations. */
internal object GroupIdOf : ContactOperationVisitor<Long?> {
    override fun addEntry(operation: ContactOperation.AddEntry): Long? = null

    override fun removeEntry(operation: ContactOperation.RemoveEntry): Long? = null

    override fun setName(operation: ContactOperation.SetName): Long? = null

    override fun setNote(operation: ContactOperation.SetNote): Long? = null

    override fun setStarred(operation: ContactOperation.SetStarred): Long? = null

    override fun addToGroup(operation: ContactOperation.AddToGroup): Long = operation.groupId

    override fun removeFromGroup(operation: ContactOperation.RemoveFromGroup): Long = operation.groupId
}
