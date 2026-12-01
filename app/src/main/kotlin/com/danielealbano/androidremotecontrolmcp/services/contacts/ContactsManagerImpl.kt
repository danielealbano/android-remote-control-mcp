package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.content.OperationApplicationException
import android.database.sqlite.SQLiteException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import com.danielealbano.androidremotecontrolmcp.data.model.ContactDetail
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroup
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.CreatedContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact
import com.danielealbano.androidremotecontrolmcp.data.repository.ContactsSettings
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ContactsManager] over the contacts logic classes. It maps their exceptions into [ContactsError], keeping the
 * exception as the cause: a `RemoteException` from a write's provider call leaves its outcome unknown, one from a read
 * means nothing was written. A [CancellationException] is always rethrown.
 */
@Singleton
class ContactsManagerImpl internal constructor(
    platform: ContactsPlatform,
    private val accounts: ContactAccounts,
) : ContactsManager {
    @Inject
    constructor(
        platform: ContactsPlatform,
        settings: ContactsSettings,
    ) : this(platform, ContactAccounts(platform, settings))

    private val contactSearch = ContactSearch(platform)
    private val reader = ContactReader(platform, accounts)
    private val groups = ContactGroups(platform, accounts)
    private val writer = ContactWriter(platform, accounts, groups)
    private val planner = ContactUpdatePlanner(platform, accounts, groups)

    override suspend fun listAccounts(): Result<List<ContactAccount>> = read { accounts.list() }

    override suspend fun search(
        query: String?,
        limit: Int,
        offset: Int,
        privacyFilter: Boolean,
    ): Result<ContactSearchPage> = read { contactSearch.search(query, limit, offset, privacyFilter) }

    override suspend fun getContact(
        contactId: Long,
        includePhoto: Boolean,
    ): Result<ContactDetail> = read { reader.read(contactId, includePhoto) }

    override suspend fun createContact(
        request: NewContact,
        markStarted: () -> Boolean,
    ): Result<CreatedContact> = write(markStarted) { started -> writer.create(request, started) }

    override suspend fun updateContact(
        contactId: Long,
        accountId: String?,
        operations: List<ContactOperation>,
        markStarted: () -> Boolean,
    ): Result<UpdatedContact> =
        write(markStarted) { started ->
            planner.update(contactId, accountId, operations, started)
        }

    override suspend fun deleteContact(contactId: Long): Result<Unit> =
        write { started ->
            writer.delete(contactId, started)
        }

    override suspend fun listGroups(accountId: String?): Result<List<ContactGroup>> = read { groups.list(accountId) }

    override suspend fun createGroup(
        accountId: String,
        title: String,
        markStarted: () -> Boolean,
    ): Result<Long?> = write(markStarted) { started -> groups.create(accountId, title, started) }

    override suspend fun renameGroup(
        groupId: Long,
        title: String,
    ): Result<Unit> = write { started -> groups.rename(groupId, title, started) }

    override suspend fun deleteGroup(groupId: Long): Result<Unit> = write { started -> groups.delete(groupId, started) }
}

private suspend fun <T> read(block: suspend () -> T): Result<T> = mapped({ false }, block)

/** Runs a write: once [markStarted] let it start, a `RemoteException` comes from its provider call. */
private suspend fun <T> write(
    markStarted: () -> Boolean = { true },
    block: suspend (markStarted: () -> Boolean) -> T,
): Result<T> {
    val started = AtomicBoolean(false)
    val tracked = { markStarted().also { started.set(it) } }
    return mapped(started::get) { block(tracked) }
}

private suspend fun <T> mapped(
    started: () -> Boolean,
    block: suspend () -> T,
): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ContactsError) {
        Result.failure(e)
    } catch (e: SecurityException) {
        Result.failure(ContactsError.PermissionDenied(e))
    } catch (e: TransactionTooLargeException) {
        Result.failure(ContactsError.TooLarge(e))
    } catch (e: RemoteException) {
        val reason = if (started()) ContactsError.Failed.Reason.UNKNOWN else ContactsError.Failed.Reason.REFUSED
        Result.failure(ContactsError.Failed(reason, e))
    } catch (e: OperationApplicationException) {
        Result.failure(ContactsError.Failed(ContactsError.Failed.Reason.CHANGED, e))
    } catch (e: IllegalArgumentException) {
        Result.failure(refused(e))
    } catch (e: IllegalStateException) {
        Result.failure(refused(e))
    } catch (e: UnsupportedOperationException) {
        Result.failure(refused(e))
    } catch (e: SQLiteException) {
        Result.failure(refused(e))
    }

private fun refused(cause: Throwable) = ContactsError.Failed(ContactsError.Failed.Reason.REFUSED, cause)
