package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.content.OperationApplicationException
import android.database.sqlite.SQLiteException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

// The R12 mapping of ContactsManagerImpl: exceptions become ContactsError, a CancellationException is rethrown

internal suspend fun <T> read(block: suspend () -> T): Result<T> = mapped({ false }, block)

/** Runs a write: once [markStarted] let it start, a `RemoteException` comes from its provider call. */
internal suspend fun <T> write(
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
