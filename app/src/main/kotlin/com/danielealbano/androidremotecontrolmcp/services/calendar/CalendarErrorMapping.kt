package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.content.OperationApplicationException
import android.database.sqlite.SQLiteException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

// The R15 mapping of CalendarManagerImpl: exceptions become CalendarError, a CancellationException is rethrown

internal suspend fun <T> calendarRead(block: suspend () -> T): Result<T> = mapped({ false }, block)

/** Runs a write: once [markStarted] let it start, a `RemoteException` comes from its provider call. */
internal suspend fun <T> calendarWrite(
    markStarted: () -> Boolean = { true },
    block: suspend (markStarted: () -> Boolean) -> T,
): Result<T> {
    val started = AtomicBoolean(false)
    val tracked = { markStarted().also { started.set(it) } }
    return mapped(started::get) { block(tracked) }
}

/**
 * Applies [writes] as one batch and returns what [afterwards] makes of the inserted ids. [markStarted] runs right
 * before the provider call: when it returns false the change is cancelled and nothing is written. From then on nothing
 * is cancelled, so [afterwards] always runs once the change was made, and it MUST NOT throw. No writes: nothing is
 * applied.
 */
internal suspend fun <T> CalendarPlatform.applyOnce(
    writes: List<CalendarWrite>,
    markStarted: () -> Boolean,
    afterwards: (insertedIds: List<Long?>) -> T,
): T {
    if (!markStarted()) throw CancellationException("The change was cancelled before it started: nothing was written")
    return withContext(NonCancellable) { afterwards(if (writes.isEmpty()) emptyList() else apply(writes)) }
}

private suspend fun <T> mapped(
    started: () -> Boolean,
    block: suspend () -> T,
): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: CalendarError) {
        Result.failure(e)
    } catch (e: SecurityException) {
        Result.failure(CalendarError.PermissionDenied(e))
    } catch (e: TransactionTooLargeException) {
        Result.failure(CalendarError.TooLarge(e))
    } catch (e: RemoteException) {
        val reason = if (started()) CalendarError.Failed.Reason.UNKNOWN else CalendarError.Failed.Reason.REFUSED
        Result.failure(CalendarError.Failed(reason, e))
    } catch (e: OperationApplicationException) {
        Result.failure(CalendarError.Failed(CalendarError.Failed.Reason.CHANGED, e))
    } catch (e: IllegalArgumentException) {
        Result.failure(refused(e))
    } catch (e: IllegalStateException) {
        Result.failure(refused(e))
    } catch (e: UnsupportedOperationException) {
        Result.failure(refused(e))
    } catch (e: SQLiteException) {
        Result.failure(refused(e))
    }

private fun refused(cause: Throwable) = CalendarError.Failed(CalendarError.Failed.Reason.REFUSED, cause)
