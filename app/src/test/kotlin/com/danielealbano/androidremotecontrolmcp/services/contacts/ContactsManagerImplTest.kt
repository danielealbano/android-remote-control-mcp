package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.content.OperationApplicationException
import android.database.sqlite.SQLiteException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ContactsManagerImpl")
class ContactsManagerImplTest {
    private val platform = FakeContactsPlatform()
    private val manager = ContactsManagerImpl(platform, ContactAccounts(platform) { "${it.type}/${it.name}" })

    private suspend fun readFailure(exception: Throwable): Throwable? {
        platform.rowsFailure = { exception }
        return manager.listGroups(null).exceptionOrNull()
    }

    private suspend fun writeFailure(exception: Throwable): Throwable? {
        platform.rowsFailure = { null }
        platform.applyFailure = exception
        return manager.deleteContact(7).exceptionOrNull()
    }

    private fun reasonOf(error: Throwable?) = assertInstanceOf(ContactsError.Failed::class.java, error).reason

    @Test
    fun `exceptions map per R12`() =
        runTest {
            platform.on(ContactsQuery.Contacts(7)) { listOf(row("_id" to 7L)) }
            val security = SecurityException("denied")

            val denied = assertInstanceOf(ContactsError.PermissionDenied::class.java, readFailure(security))
            assertSame(security, denied.cause)
            assertInstanceOf(
                ContactsError.PermissionDenied::class.java,
                manager.findByNumber("+15555550100").exceptionOrNull(),
            )
            assertInstanceOf(ContactsError.TooLarge::class.java, readFailure(TransactionTooLargeException()))
            assertEquals(ContactsError.Failed.Reason.REFUSED, reasonOf(readFailure(RemoteException())))
            listOf(
                IllegalArgumentException(),
                IllegalStateException(),
                UnsupportedOperationException(),
                SQLiteException(),
            ).forEach { assertEquals(ContactsError.Failed.Reason.REFUSED, reasonOf(readFailure(it))) }
            val notFound = ContactsError.NotFound(ContactsError.IdKind.GROUP)
            assertSame(notFound, readFailure(notFound))

            // A RemoteException from a write's provider call leaves its outcome unknown
            assertEquals(ContactsError.Failed.Reason.UNKNOWN, reasonOf(writeFailure(RemoteException())))
            assertEquals(ContactsError.Failed.Reason.CHANGED, reasonOf(writeFailure(OperationApplicationException())))
            assertInstanceOf(ContactsError.TooLarge::class.java, writeFailure(TransactionTooLargeException()))
            assertInstanceOf(ContactsError.PermissionDenied::class.java, writeFailure(SecurityException()))
            assertEquals(ContactsError.Failed.Reason.REFUSED, reasonOf(writeFailure(IllegalArgumentException())))

            // Before the change starts, a RemoteException means nothing was written
            platform.applyFailure = null
            platform.rowsFailure = { RemoteException() }
            assertEquals(ContactsError.Failed.Reason.REFUSED, reasonOf(manager.deleteContact(7).exceptionOrNull()))

            platform.rowsFailure = { CancellationException("cancelled") }
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.listGroups(null) }.exceptionOrNull(),
            )
            platform.rowsFailure = { null }
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.createGroup("null/null", "Team") { false } }.exceptionOrNull(),
            )
        }
}
