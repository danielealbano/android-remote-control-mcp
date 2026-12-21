package com.danielealbano.androidremotecontrolmcp.services.sms

import android.database.sqlite.SQLiteException
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

class SmsProviderImpl
    @Inject
    constructor(
        private val platform: SmsPlatform,
        private val calls: CallsManager,
        @IoDispatcher private val io: CoroutineDispatcher,
    ) : SmsProvider {
        override suspend fun query(
            filter: SmsFilter,
            limit: Int,
            offset: Int,
        ): List<SmsRow> =
            guarded("Could not read SMS") {
                platform.query(filter, limit, offset)
            }

        override suspend fun send(
            request: SmsRequest,
            markStarted: () -> Boolean,
        ): SmsSendResult =
            guarded("Android could not submit the SMS. Check the phone before trying again.") {
                if (!platform.isMessagingSupported()) throw McpToolException.ActionFailed("SMS sending unsupported")
                val account = resolveAccount(request.accountId)
                platform.prepare(request, account).use { sms ->
                    val tracker = SmsSendTracker(sms.parts)
                    if (!markStarted()) throw CancellationException("Cancelled before SMS submission")
                    sms.submit(tracker::accept)
                    tracker.await(request.waitSeconds)
                }
            }

        // SmsManager silently falls back to the default phone for an unknown subscription.
        private suspend fun resolveAccount(id: Long?): Int {
            if (id == null) return defaultAccount()
            if (!platform.canSelectAccount()) throw McpToolException.PermissionDenied("Calls permission required")
            val accounts = activeAccounts()
            return accounts.firstOrNull { it.accountId.toLong() == id }?.accountId
                ?: throw CallsError.AccountNotFound()
        }

        private fun defaultAccount(): Int =
            platform.defaultAccountId().takeIf { it in 0 until Int.MAX_VALUE }
                ?: throw McpToolException.ActionFailed("No default SMS account. Choose a default SMS SIM.")

        private suspend fun activeAccounts() =
            calls.listAccounts().getOrElse { throw McpToolException.ActionFailed("Cannot verify SMS account") }

        private suspend fun <T> guarded(
            failure: String,
            block: suspend () -> T,
        ): T =
            withContext(io) {
                try {
                    if (!platform.isGranted()) throw McpToolException.PermissionDenied("SMS permission required")
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SecurityException) {
                    throw McpToolException.PermissionDenied("SMS access denied")
                } catch (_: SQLiteException) {
                    throw McpToolException.ActionFailed("Could not read SMS")
                } catch (_: IllegalArgumentException) {
                    throw McpToolException.ActionFailed(failure)
                } catch (_: IllegalStateException) {
                    throw McpToolException.ActionFailed(failure)
                } catch (_: UnsupportedOperationException) {
                    throw McpToolException.ActionFailed(failure)
                }
            }
    }
