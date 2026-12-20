package com.danielealbano.androidremotecontrolmcp.services.calls

import android.database.sqlite.SQLiteException
import kotlinx.coroutines.CancellationException

// The R11 mapping of CallsManagerImpl: exceptions become CallsError, a CancellationException is rethrown

/** Reads the phone state: an Android refusal is [CallsError.Refused] with `read`. */
internal suspend fun <T> callsRead(block: suspend () -> T): Result<T> = mapped({ CallsError.Refused(true, it) }, block)

/** Runs a call action: an Android refusal is [CallsError.Refused]. */
internal suspend fun <T> callsAction(block: suspend () -> T): Result<T> =
    mapped(
        { CallsError.Refused(false, it) },
        block,
    )

/** Reads the call log: every refusal, from the provider or from Telecom and Telephony, is unreadable. */
internal suspend fun <T> callLogRead(block: suspend () -> T): Result<T> = mapped(CallsError::CallLogUnreadable, block)

/** [block]'s result, or false when it fails with one of the R11 exceptions; a cancellation is rethrown. */
internal suspend fun falseOnFailure(block: suspend () -> Boolean): Boolean =
    mapped({ CallsError.Refused(true, it) }, block).getOrDefault(false)

private suspend fun <T> mapped(
    refused: (Throwable) -> CallsError,
    block: suspend () -> T,
): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: CallsError) {
        Result.failure(e)
    } catch (e: SecurityException) {
        Result.failure(CallsError.PermissionDenied(e))
    } catch (e: SQLiteException) {
        Result.failure(CallsError.CallLogUnreadable(e))
    } catch (e: IllegalArgumentException) {
        Result.failure(refused(e))
    } catch (e: IllegalStateException) {
        Result.failure(refused(e))
    } catch (e: UnsupportedOperationException) {
        Result.failure(refused(e))
    }
