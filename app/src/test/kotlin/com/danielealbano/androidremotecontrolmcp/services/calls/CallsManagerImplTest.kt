package com.danielealbano.androidremotecontrolmcp.services.calls

import android.database.sqlite.SQLiteException
import android.telephony.TelephonyManager
import com.danielealbano.androidremotecontrolmcp.data.model.CallActionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateKind
import com.danielealbano.androidremotecontrolmcp.data.model.SimNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val RINGING = TelephonyManager.CALL_STATE_RINGING
private const val OFFHOOK = TelephonyManager.CALL_STATE_OFFHOOK
private const val WAIT_MS = 3_000L

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("CallsManagerImpl")
class CallsManagerImplTest {
    private val platform =
        FakeCallsPlatform().apply {
            sims = simData(listOf(SubscriptionData(1, 0, "Home", "A"), SubscriptionData(2, 1, "Work", "B")))
        }
    private val callLog = FakeCallLogPlatform()
    private val manager = CallsManagerImpl(platform, callLog)

    private suspend fun failureOf(block: suspend () -> Result<*>): Throwable? = block().exceptionOrNull()

    @Test
    fun `own numbers and call state`() =
        runTest {
            platform.ownNumbers[1] = "+15555550100"
            assertEquals(
                listOf(SimNumber(1, 0, "+15555550100"), SimNumber(2, 1, null)),
                manager.simNumbers().getOrThrow(),
            )

            val idle = manager.callState().getOrThrow()
            assertEquals(CallStateKind.IDLE to null, idle.state to idle.account)
            assertNull(idle.number)

            // Ringing wins over a call in progress, on whichever slot
            platform.states[1] = OFFHOOK
            platform.states[2] = RINGING
            platform.currentNumbers[2] = "+15555550101"
            val ringing = manager.callState().getOrThrow()
            assertEquals(CallStateKind.RINGING, ringing.state)
            assertEquals(2, ringing.account?.accountId)
            assertEquals("+15555550101", ringing.number)

            platform.states.remove(2)
            val inCall = manager.callState().getOrThrow()
            assertEquals(CallStateKind.IN_CALL to 1, inCall.state to inCall.account?.accountId)
            assertNull(inCall.number)
        }

    @Test
    fun `place call`() =
        runTest {
            platform.afterPlace = { platform.states[2] = OFFHOOK }
            assertEquals(CallActionStatus.DIALING, manager.placeCall("*123#", 2L, true) { true }.getOrThrow())
            assertEquals(PlacedCall("*123#", "2", HANDLE_COMPONENT, true), platform.placed.single())

            platform.states.clear()
            platform.afterPlace = {}
            val start = currentTime
            assertEquals(
                CallActionStatus.REQUESTED_NO_START,
                manager.placeCall("+15555550102", null, false) { true }.getOrThrow(),
            )
            assertEquals(PlacedCall("+15555550102", null, null, false), platform.placed.last())
            assertTrue(currentTime - start >= WAIT_MS)

            // A call already in progress: requested at once, without waiting
            platform.states[1] = OFFHOOK
            val busyStart = currentTime
            assertEquals(
                CallActionStatus.REQUESTED_BUSY,
                manager.placeCall("+15555550103", 1L, false) { true }.getOrThrow(),
            )
            assertEquals(busyStart, currentTime)

            // A failure while waiting, after Android took the call, is still requested
            platform.states.clear()
            platform.afterPlace = { platform.stateFailure = IllegalStateException("radio off") }
            assertEquals(
                CallActionStatus.REQUESTED_NO_START,
                manager.placeCall("+15555550104", null, false) { true }.getOrThrow(),
            )
            platform.stateFailure = null

            val placed = platform.placed.size
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.placeCall("+15555550105", null, false) { false } }.exceptionOrNull(),
            )
            assertInstanceOf(
                CallsError.AccountNotFound::class.java,
                failureOf { manager.placeCall("+15555550106", 9L, false) { true } },
            )
            assertEquals(placed, platform.placed.size)
        }

    @Test
    fun `answer reject end`() =
        runTest {
            assertInstanceOf(CallsError.NoRingingCall::class.java, failureOf { manager.answer() })
            assertInstanceOf(CallsError.NoRingingCall::class.java, failureOf { manager.reject() })
            assertInstanceOf(CallsError.NoCall::class.java, failureOf { manager.end() })
            assertEquals(0, platform.accepted + platform.ended)

            platform.states[1] = RINGING
            platform.afterAccept = { platform.states[1] = OFFHOOK }
            assertEquals(CallActionStatus.ANSWERED, manager.answer().getOrThrow())
            platform.states[1] = RINGING
            platform.afterAccept = {}
            assertEquals(CallActionStatus.REQUESTED_NOT_ACTIVE, manager.answer().getOrThrow())
            platform.afterAccept = { platform.stateFailure = IllegalArgumentException("gone") }
            assertEquals(CallActionStatus.REQUESTED_NOT_ACTIVE, manager.answer().getOrThrow())
            platform.stateFailure = null

            assertInstanceOf(CallsError.CallRinging::class.java, failureOf { manager.end() })
            platform.inCall = true
            assertInstanceOf(CallsError.AnotherCallInProgress::class.java, failureOf { manager.reject() })
            assertEquals(0, platform.ended)
            platform.inCall = false
            platform.endResult = false
            val notRejected = assertInstanceOf(CallsError.NotEnded::class.java, failureOf { manager.reject() })
            assertTrue(notRejected.rejecting)
            platform.endResult = true
            assertEquals(CallActionStatus.REJECTED, manager.reject().getOrThrow())

            platform.states[1] = OFFHOOK
            platform.endResult = false
            val notEnded = assertInstanceOf(CallsError.NotEnded::class.java, failureOf { manager.end() })
            assertFalse(notEnded.rejecting)
            platform.endResult = true
            assertEquals(CallActionStatus.ENDED, manager.end().getOrThrow())
        }

    @Test
    fun `exceptions map per R11`() =
        runTest {
            val security = SecurityException("denied")
            platform.failure = security
            val denied = assertInstanceOf(CallsError.PermissionDenied::class.java, failureOf { manager.listAccounts() })
            assertSame(security, denied.cause)
            listOf(IllegalArgumentException(), IllegalStateException(), UnsupportedOperationException()).forEach {
                platform.failure = it
                val read = assertInstanceOf(CallsError.Refused::class.java, failureOf { manager.listAccounts() })
                assertTrue(read.read)
                val action = assertInstanceOf(CallsError.Refused::class.java, failureOf { manager.end() })
                assertFalse(action.read)
            }
            platform.failure = null

            val filter = CallLogFilter(null, null, null, null)
            listOf(SQLiteException(), IllegalArgumentException(), IllegalStateException()).forEach {
                callLog.failure = it
                assertInstanceOf(
                    CallsError.CallLogUnreadable::class.java,
                    failureOf { manager.searchCallLog(filter, 50, 0) },
                )
                assertInstanceOf(CallsError.CallLogUnreadable::class.java, failureOf { manager.latestCallLogId() })
            }
            // In the call log search, a Telecom refusal is unreadable too
            callLog.failure = null
            platform.failure = UnsupportedOperationException()
            callLog.rows = listOf(logRow("_id" to 1L))
            assertInstanceOf(
                CallsError.CallLogUnreadable::class.java,
                failureOf { manager.searchCallLog(filter, 50, 0) },
            )
            platform.failure = null
            callLog.failure = SecurityException()
            assertInstanceOf(CallsError.PermissionDenied::class.java, failureOf { manager.callLogRowFor(null, 0L) })

            callLog.failure = CancellationException("cancelled")
            assertInstanceOf(
                CancellationException::class.java,
                runCatching { manager.latestCallLogId() }.exceptionOrNull(),
            )
        }
}
