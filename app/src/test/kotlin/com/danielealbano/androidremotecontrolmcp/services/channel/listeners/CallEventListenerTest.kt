package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.telephony.TelephonyManager
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.CallContact
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.CallParty
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import com.danielealbano.androidremotecontrolmcp.data.model.CallsChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEvent
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsError
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import com.danielealbano.androidremotecontrolmcp.services.calls.FakeCallsPlatform
import com.danielealbano.androidremotecontrolmcp.services.calls.HANDLE_COMPONENT
import com.danielealbano.androidremotecontrolmcp.services.channel.EventDispatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

private const val NUMBER = "+15555550100"
private const val OTHER = "+15555550199"
private const val NAME = "Ann Lee"
private const val LATEST_ID = 10L

// Past the 1 s baseline timer and the 5 row reads 200 ms apart
private const val SETTLE_MS = 2_000L
private const val IDLE = TelephonyManager.CALL_STATE_IDLE
private const val RINGING = TelephonyManager.CALL_STATE_RINGING
private const val OFFHOOK = TelephonyManager.CALL_STATE_OFFHOOK
private val SIM_1 = SimAccount(1, 0, "Home", "Carrier A", true, "1", HANDLE_COMPONENT)
private val SIM_2 = SimAccount(2, 1, "Work", "Carrier B", false, "2", HANDLE_COMPONENT)
private val ALL_ON = CallsChannelConfig(enabled = true)
private val ENDS_ONLY = ALL_ON.copy(notifyOnRinging = false, notifyOnStarted = false)

private fun row(
    type: CallType,
    number: String? = NUMBER,
    account: SimAccount? = SIM_1,
) = CallLogEntry(LATEST_ID + 1, number, type, 0L, 42L, account)

private fun ChannelEvent.str(key: String): String? = (data.jsonObject[key] as? JsonPrimitive)?.contentOrNull

/** Each event as its eventType, direction, number and accountId. */
private fun List<ChannelEvent>.summary(): List<List<String?>> =
    map { listOf(it.str("eventType"), it.str("direction"), it.str("number"), it.str("accountId")) }

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("CallEventListener")
class CallEventListenerTest {
    private val platform = FakeCallsPlatform()
    private val callsManager = mockk<CallsManager>()
    private val resolver = mockk<CallPartyResolver>()
    private val dispatcher = mockk<EventDispatcher>(relaxed = true)
    private val events = mutableListOf<ChannelEvent>()
    private val logs = mutableListOf<String>()

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } answers {
            logs += secondArg<String>()
            0
        }
        every { Log.w(any(), any<String>()) } answers {
            logs += secondArg<String>()
            0
        }
        coEvery { callsManager.listAccounts() } returns Result.success(listOf(SIM_1, SIM_2))
        coEvery { callsManager.latestCallLogId() } returns Result.success(LATEST_ID)
        coEvery { callsManager.callLogRowFor(any(), any()) } returns Result.success(null)
        coEvery { resolver.resolve(any(), any()) } answers {
            firstArg<List<String?>>().map { number -> CallParty(number, number?.let { CallContact(7, NAME) }) }
        }
        coEvery { dispatcher.dispatch(capture(events)) } returns Result.success(Unit)
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    /** A started listener whose registration has returned, before its baseline timer fires. */
    private fun TestScope.started(config: CallsChannelConfig = ALL_ON): CallEventListener =
        CallEventListener(dispatcher, backgroundScope, platform, callsManager, resolver).also {
            it.start(config)
            runCurrent()
        }

    /**
     * Runs the listener for [SETTLE_MS] of virtual time. Its queue runs in `backgroundScope`, which `advanceUntilIdle`
     * does not run once only background work is left.
     */
    private fun TestScope.settle() {
        advanceTimeBy(SETTLE_MS)
        runCurrent()
    }

    /** Android reports [state] with [number]; [sim] is the only account in that state. */
    private fun TestScope.call(
        state: Int,
        number: String? = null,
        sim: Int? = null,
    ) {
        platform.states.clear()
        sim?.let { platform.states[it] = state }
        checkNotNull(platform.listener).invoke(state, number)
        settle()
    }

    @Test
    fun `baseline emits nothing`() =
        runTest {
            started()
            settle()
            assertTrue(events.isEmpty())

            // A RINGING baseline, repeated, is a followed incoming call: answering it is `started`
            started()
            call(RINGING, NUMBER, sim = 1)
            call(RINGING, NUMBER, sim = 1)
            assertTrue(events.isEmpty())
            call(OFFHOOK, NUMBER, sim = 1)
            assertEquals(listOf(listOf("started", "incoming", NUMBER, "1")), events.summary())

            // An OFFHOOK baseline is a call already in progress: its end has no direction
            events.clear()
            started()
            call(OFFHOOK, NUMBER, sim = 1)
            call(IDLE)
            assertEquals(listOf(listOf("ended", null, NUMBER, "1")), events.summary())
        }

    @Test
    fun `transitions`() =
        runTest {
            started()
            call(IDLE)
            call(RINGING, NUMBER, sim = 2)
            call(OFFHOOK, NUMBER, sim = 2)
            call(RINGING, OTHER, sim = 1)
            call(OFFHOOK, OTHER, sim = 1)
            coEvery { callsManager.callLogRowFor(NUMBER, LATEST_ID) } returns
                Result.success(row(CallType.INCOMING, account = SIM_2))
            call(IDLE)
            call(OFFHOOK, OTHER, sim = 1)
            call(IDLE)

            assertEquals(
                listOf(
                    listOf("ringing", "incoming", NUMBER, "2"),
                    listOf("started", "incoming", NUMBER, "2"),
                    listOf("ringing", "incoming", OTHER, "1"),
                    listOf("ended", "incoming", NUMBER, "2"),
                    listOf("started", "outgoing", OTHER, "1"),
                    listOf("ended", "outgoing", OTHER, "1"),
                ),
                events.summary(),
            )
            assertEquals("incoming", events[3].str("callType"))
            val contact =
                events[0]
                    .data.jsonObject
                    .getValue("contact")
                    .jsonObject
            assertEquals(NAME, contact["displayName"]?.jsonPrimitive?.content)
            coVerifyOrder {
                callsManager.listAccounts()
                callsManager.latestCallLogId()
                resolver.resolve(listOf(NUMBER), true)
                dispatcher.dispatch(any())
            }
            coVerify(exactly = 0) { resolver.resolve(any(), false) }
            assertTrue(logs.none { log -> listOf(NUMBER, OTHER, NAME, "Home", "Carrier").any { it in log } })

            // After call waiting, a followed call with no number reads no row
            events.clear()
            call(OFFHOOK, null, sim = 1)
            call(RINGING, OTHER, sim = 2)
            call(IDLE)
            coVerify(exactly = 0) { callsManager.callLogRowFor(null, any()) }
            assertEquals(listOf("started", "ringing", "ended"), events.map { it.str("eventType") })
            assertNull(events.last().str("callType"))
        }

    @Test
    fun `run gate`() {
        assertTrue(shouldRunCallEvents(ALL_ON, permitted = true, callingSupported = true))
        assertFalse(shouldRunCallEvents(ALL_ON.copy(enabled = false), permitted = true, callingSupported = true))
        assertFalse(shouldRunCallEvents(ALL_ON, permitted = false, callingSupported = true))
        assertFalse(shouldRunCallEvents(ALL_ON, permitted = true, callingSupported = false))
    }

    @Nested
    @DisplayName("missed and ended")
    inner class MissedAndEnded {
        @Test
        fun `the row type and OFFHOOK decide`() =
            runTest {
                started(ENDS_ONLY)
                call(IDLE)
                listOf(CallType.MISSED, CallType.REJECTED, null).forEach { type ->
                    coEvery { callsManager.callLogRowFor(NUMBER, LATEST_ID) } returns
                        Result.success(type?.let { row(it) })
                    call(RINGING, NUMBER, sim = 1)
                    call(IDLE)
                }
                call(OFFHOOK, NUMBER, sim = 1)
                call(IDLE)

                // A found row is read once, a missing one 5 times
                coVerify(exactly = 12) { callsManager.callLogRowFor(NUMBER, LATEST_ID) }
                assertEquals(listOf("missed", "ended", "missed", "ended"), events.map { it.str("eventType") })
                assertEquals(listOf("missed", "rejected", null, null), events.map { it.str("callType") })
                assertEquals(listOf("42", "42", null, null), events.map { it.str("durationSeconds") })
            }

        @Test
        fun `a late first callback is a transition from IDLE`() =
            runTest {
                started()
                settle()
                call(RINGING, NUMBER, sim = 1)
                assertEquals(listOf(listOf("ringing", "incoming", NUMBER, "1")), events.summary())
            }

        @Test
        fun `the row's account wins and its number fills a missing one`() =
            runTest {
                started(ENDS_ONLY)
                call(IDLE)
                coEvery { callsManager.callLogRowFor(null, LATEST_ID) } returnsMany
                    listOf(
                        Result.success(row(CallType.INCOMING, account = SIM_2)),
                        // A hidden presentation keeps the number null; an unmapped row keeps the SIM
                        Result.success(row(CallType.INCOMING, number = null, account = null)),
                    )
                repeat(2) {
                    call(RINGING, "", sim = 1)
                    call(OFFHOOK, "", sim = 1)
                    call(IDLE)
                }
                assertEquals(
                    listOf(listOf("ended", "incoming", NUMBER, "2"), listOf("ended", "incoming", null, "1")),
                    events.summary(),
                )
            }

        @Test
        fun `the row comes after the call's start id, and a failure gives nulls`() =
            runTest {
                started(ENDS_ONLY)
                call(IDLE)
                val unreadable = CallsError.CallLogUnreadable(IllegalStateException())
                coEvery { callsManager.latestCallLogId() } returnsMany
                    listOf(Result.success(15L), Result.failure(unreadable), Result.success(16L))
                coEvery { callsManager.callLogRowFor(NUMBER, 15L) } returns Result.success(row(CallType.OUTGOING))
                coEvery { callsManager.callLogRowFor(NUMBER, 16L) } returns Result.failure(unreadable)
                repeat(3) {
                    call(OFFHOOK, NUMBER, sim = 1)
                    call(IDLE)
                }

                // The id is read once per call, when it starts, so a redial's earlier row is never used
                coVerify(exactly = 3) { callsManager.latestCallLogId() }
                coVerify(exactly = 1) { callsManager.callLogRowFor(NUMBER, 15L) }
                coVerify(exactly = 5) { callsManager.callLogRowFor(NUMBER, 16L) }
                coVerify(exactly = 6) { callsManager.callLogRowFor(any(), any()) }
                assertEquals(listOf("outgoing", null, null), events.map { it.str("callType") })
            }
    }

    @Test
    fun `toggles and lifecycle`() =
        runTest {
            listOf(
                ALL_ON.copy(notifyOnRinging = false) to listOf("started", "ended", "missed"),
                ALL_ON.copy(notifyOnStarted = false) to listOf("ringing", "ended", "ringing", "missed"),
                ALL_ON.copy(notifyOnEnded = false) to listOf("ringing", "started", "ringing", "missed"),
                ALL_ON.copy(notifyOnMissed = false) to listOf("ringing", "started", "ended", "ringing"),
            ).forEach { (config, expected) ->
                events.clear()
                val listener = started(config)
                call(IDLE)
                listOf(RINGING, OFFHOOK, IDLE, RINGING, IDLE).forEach { call(it, NUMBER, sim = 1) }
                assertEquals(expected, events.map { it.str("eventType") }, config.toString())
                listener.stop()
            }

            // stop() closes the registration once; a later callback emits nothing
            platform.closed = 0
            events.clear()
            val listener = started()
            call(IDLE)
            listener.stop()
            listener.stop()
            assertEquals(1, platform.closed)
            call(RINGING, NUMBER, sim = 1)
            assertTrue(events.isEmpty())

            // A registration still in progress when stop() comes is closed at once
            platform.closed = 0
            lateinit var stopping: CallEventListener
            platform.duringRegister = { stopping.stop() }
            stopping = CallEventListener(dispatcher, backgroundScope, platform, callsManager, resolver)
            stopping.start(ALL_ON)
            runCurrent()
            platform.duringRegister = {}
            assertEquals(1, platform.closed)
            call(RINGING, NUMBER, sim = 1)
            assertTrue(events.isEmpty())

            // updateConfig applies the toggles
            val updated = started(ALL_ON.copy(notifyOnRinging = false))
            call(IDLE)
            updated.updateConfig(ALL_ON)
            call(RINGING, NUMBER, sim = 1)
            assertEquals(listOf("ringing"), events.map { it.str("eventType") })
        }

    @Test
    fun `registration refused`() =
        runTest {
            listOf(
                SecurityException(),
                IllegalArgumentException(),
                IllegalStateException(),
                UnsupportedOperationException(),
            ).forEach { refusal ->
                platform.failure = refusal
                started()
                settle()
                assertNull(platform.listener, refusal.javaClass.simpleName)
            }
            assertTrue(events.isEmpty())
            coVerify(exactly = 0) { callsManager.listAccounts() }
            assertTrue(logs.any { "SecurityException" in it })

            // A failed SIM lookup gives a null SIM
            platform.failure = null
            started()
            call(IDLE)
            platform.stateFailure = SecurityException()
            call(RINGING, NUMBER, sim = 1)
            call(IDLE)
            platform.stateFailure = null
            coEvery { callsManager.listAccounts() } returns Result.failure(CallsError.PermissionDenied(null))
            call(RINGING, NUMBER, sim = 1)
            assertEquals(listOf("ringing", "missed", "ringing"), events.map { it.str("eventType") })
            assertEquals(listOf(null, null, null), events.map { it.str("accountId") })
        }
}
