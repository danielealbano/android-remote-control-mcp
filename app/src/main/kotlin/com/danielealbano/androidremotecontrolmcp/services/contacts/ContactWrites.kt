package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.database.sqlite.SQLiteException
import android.os.RemoteException
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

private const val TAG = "MCP:ContactWrites"

/** The raw contact a new data row goes to: an existing one, or the one inserted at [Inserted.index] of the batch. */
internal sealed interface RawContactRef {
    data class Existing(
        val rawContactId: Long,
    ) : RawContactRef

    data class Inserted(
        val index: Int,
    ) : RawContactRef
}

/** A raw contact insert into [key] with [starred]. */
internal fun rawContactInsert(
    key: AccountKey,
    starred: Boolean,
): ContactWrite =
    ContactWrite(
        ContactWrite.Kind.INSERT,
        ContactWriteTarget.Table(ContactsQuery.RawContacts),
        mapOf(
            RawContacts.ACCOUNT_TYPE to key.type,
            RawContacts.ACCOUNT_NAME to key.name,
            RawContacts.STARRED to if (starred) 1 else 0,
        ),
    )

/** A data row insert of [values] into [rawContact]. */
internal fun dataInsert(
    rawContact: RawContactRef,
    values: Map<String, Any?>,
): ContactWrite {
    val table = ContactWriteTarget.Table(ContactsQuery.Data)
    return when (rawContact) {
        is RawContactRef.Existing -> {
            ContactWrite(ContactWrite.Kind.INSERT, table, values + (Data.RAW_CONTACT_ID to rawContact.rawContactId))
        }

        is RawContactRef.Inserted -> {
            val backReferences = mapOf(Data.RAW_CONTACT_ID to rawContact.index)
            ContactWrite(ContactWrite.Kind.INSERT, table, values, backReferences = backReferences)
        }
    }
}

/** The values of a membership row of [groupId]. */
internal fun membershipValues(groupId: Long): Map<String, Any?> =
    mapOf(
        Data.MIMETYPE to GROUP_MEMBERSHIP_MIME,
        GROUP_ROW_ID to groupId,
    )

/** The delete of the data row [rowId] of [rawContactId], which must still be there. */
internal fun dataDelete(
    rowId: Long,
    rawContactId: Long,
): ContactWrite =
    ContactWrite(
        ContactWrite.Kind.DELETE,
        ContactWriteTarget.Table(ContactsQuery.Data),
        selection = "${Data._ID}=? AND ${Data.RAW_CONTACT_ID}=?",
        selectionArgs = listOf(rowId.toString(), rawContactId.toString()),
        expectedCount = 1,
    )

/** The assert that the raw contact [rawContactId] still exists, so a batch never writes to a removed part. */
internal fun rawContactAssert(rawContactId: Long): ContactWrite =
    ContactWrite(
        ContactWrite.Kind.ASSERT,
        ContactWriteTarget.Table(ContactsQuery.RawContacts),
        selection = "${RawContacts._ID}=? AND ${RawContacts.DELETED}=0",
        selectionArgs = listOf(rawContactId.toString()),
        expectedCount = 1,
    )

/**
 * Applies [writes] as one batch and returns what [afterwards] makes of the inserted ids. A batch of 500 or more
 * operations is [ContactsError.TooLarge] before anything starts. [markStarted] runs right before the provider call:
 * when it returns false the change is cancelled and nothing is written. From then on nothing is cancelled, so
 * [afterwards] always runs once the change was made, and it MUST NOT throw. No writes: nothing is applied.
 */
internal suspend fun <T> ContactsPlatform.applyOnce(
    writes: List<ContactWrite>,
    markStarted: () -> Boolean,
    afterwards: suspend (insertedIds: List<Long?>) -> T,
): T {
    if (writes.size >= MAX_BATCH_OPERATIONS) contactsFailure(ContactsError.TooLarge(null))
    if (!markStarted()) throw CancellationException("The change was cancelled before it started: nothing was written")
    return withContext(NonCancellable) { afterwards(if (writes.isEmpty()) emptyList() else apply(writes)) }
}

/**
 * The contact the raw contact [rawContactId] belongs to now, or null when a read failure of the R12 table stops it
 * (logged). Any other exception, a [CancellationException] included, is rethrown.
 */
internal suspend fun ContactsPlatform.readContactId(rawContactId: Long): Long? =
    runCatching {
        rows(
            ContactsQuery.RawContacts,
            listOf(RawContacts.CONTACT_ID),
            "${RawContacts._ID}=?",
            listOf(rawContactId.toString()),
        ).firstOrNull()?.long(RawContacts.CONTACT_ID)
    }.getOrElse { error ->
        // Checked first: a CancellationException is an IllegalStateException
        if (error is CancellationException || !error.isReadFailure()) throw error
        Log.w(TAG, "contact_id could not be read back: ${error.javaClass.simpleName}")
        null
    }

/** An exception of the R12 table that a provider read can throw; a null cursor is an `IllegalStateException`. */
private fun Throwable.isReadFailure(): Boolean =
    this is SecurityException ||
        this is RemoteException ||
        this is IllegalArgumentException ||
        this is IllegalStateException ||
        this is UnsupportedOperationException ||
        this is SQLiteException
