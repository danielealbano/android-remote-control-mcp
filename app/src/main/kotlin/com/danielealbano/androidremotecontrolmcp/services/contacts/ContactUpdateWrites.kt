package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.Contacts

/** The part an update writes its new rows to: an existing part, or a new one created in [New.key] and linked. */
internal sealed interface UpdateTarget {
    val key: AccountKey

    class Existing(
        val part: PartState,
    ) : UpdateTarget {
        override val key: AccountKey get() = part.key
    }

    class New(
        override val key: AccountKey,
    ) : UpdateTarget
}

/** An update's batch: [addedIndexes] are the inserts of its add operations, [newPartIndex] the new part's insert. */
internal class AssembledUpdate(
    val writes: List<ContactWrite>,
    val addedIndexes: List<Int>,
    val newPartIndex: Int?,
)

/**
 * The writes an update's operations ask for, in operation order. A write to the new part takes its insert index once
 * the batch is assembled, as the asserts come first.
 */
internal class ContactUpdateWrites(
    private val state: ContactUpdateState,
) {
    private val pending = mutableListOf<(newPartIndex: Int?) -> ContactWrite>()
    private val addedPositions = mutableListOf<Int>()
    private val writtenParts = linkedSetOf<Long>()

    /** Inserts a data row of [values] into [target]; [added] marks the insert of an add operation. */
    fun insert(
        target: UpdateTarget,
        values: Map<String, Any?>,
        added: Boolean = false,
    ) {
        if (added) addedPositions += pending.size
        when (target) {
            is UpdateTarget.Existing -> {
                val rawContactId = target.part.rawContactId
                writtenParts += rawContactId
                pending += { dataInsert(RawContactRef.Existing(rawContactId), values) }
            }

            is UpdateTarget.New -> {
                pending += { index -> dataInsert(RawContactRef.Inserted(checkNotNull(index)), values) }
            }
        }
    }

    fun delete(row: DataRowState) {
        writtenParts += row.rawContactId
        pending += { dataDelete(row.rowId, row.rawContactId) }
    }

    /**
     * Deletes every [mimeType] row of [target] (a name or note about to be replaced); a read-only one refuses the
     * update with [readOnly]. A new part has none.
     */
    fun deleteAll(
        target: UpdateTarget,
        mimeType: String,
        readOnly: ContactsError.ReadOnlyKind,
    ) {
        if (target !is UpdateTarget.Existing) return
        val rows = state.rowsOf(target.part.rawContactId, mimeType)
        if (rows.any { it.rowId in state.readOnlyRowIds }) contactsFailure(ContactsError.ReadOnly(readOnly))
        rows.forEach(::delete)
    }

    /**
     * The batch: an assert on every existing part written to (and on the part a new one is linked to), the new part
     * and its link, the operations' writes, then the contact's starring when [starred] changes it.
     */
    fun assemble(
        target: UpdateTarget?,
        starred: Boolean?,
    ): AssembledUpdate {
        val writes = mutableListOf<ContactWrite>()
        val linkedTo = state.firstPart.rawContactId.takeIf { target is UpdateTarget.New }
        (writtenParts + listOfNotNull(linkedTo)).forEach { writes += rawContactAssert(it) }
        val newPartIndex =
            (target as? UpdateTarget.New)?.let {
                writes.size.also { index ->
                    writes += rawContactInsert(it.key, state.starred)
                    writes += linkWrite(checkNotNull(linkedTo), index)
                }
            }
        val addedIndexes = mutableListOf<Int>()
        pending.forEachIndexed { position, write ->
            if (position in addedPositions) addedIndexes += writes.size
            writes += write(newPartIndex)
        }
        if (starred != null && starred != state.starred) writes += starredWrite(starred)
        return AssembledUpdate(writes, addedIndexes, newPartIndex)
    }

    /** Keeps the new part (inserted at [newPartIndex]) with [rawContactId]; the provider has no insert there. */
    private fun linkWrite(
        rawContactId: Long,
        newPartIndex: Int,
    ): ContactWrite =
        ContactWrite(
            ContactWrite.Kind.UPDATE,
            ContactWriteTarget.AggregationExceptions,
            mapOf(
                AggregationExceptions.TYPE to AggregationExceptions.TYPE_KEEP_TOGETHER,
                AggregationExceptions.RAW_CONTACT_ID1 to rawContactId,
            ),
            backReferences = mapOf(AggregationExceptions.RAW_CONTACT_ID2 to newPartIndex),
        )

    /** Stars or unstars the whole contact, as the stock Contacts app does. */
    private fun starredWrite(starred: Boolean): ContactWrite =
        ContactWrite(
            ContactWrite.Kind.UPDATE,
            ContactWriteTarget.Table(ContactsQuery.Contacts(state.contactId)),
            mapOf(Contacts.STARRED to if (starred) 1 else 0),
            expectedCount = 1,
        )
}
