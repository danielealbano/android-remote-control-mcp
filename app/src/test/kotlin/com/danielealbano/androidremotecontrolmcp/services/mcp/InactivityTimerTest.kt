package com.danielealbano.androidremotecontrolmcp.services.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("InactivityTimer")
class InactivityTimerTest {
    /** The alarm and the clock of the phone: [passMinutes] moves the clock, delivering the alarm when it is due. */
    private class FakePhone : WakeAlarm {
        var nowMs = 1_000_000L
        var sets = 0
        var dozing = false
        private var pending: Pair<Long, () -> Unit>? = null

        val pendingInMinutes: Long?
            get() = pending?.let { (it.first - nowMs) / MINUTE_MS }

        override fun set(
            atElapsedMs: Long,
            onAlarm: () -> Unit,
        ) {
            sets++
            pending = atElapsedMs to onAlarm
        }

        override fun cancel() {
            pending = null
        }

        fun passMinutes(minutes: Int) {
            repeat(minutes) {
                nowMs += MINUTE_MS
                if (!dozing) deliverDue()
            }
        }

        fun deliverDue() {
            val due = pending?.takeIf { it.first <= nowMs } ?: return
            pending = null
            due.second()
        }
    }

    private val phone = FakePhone()
    private val timer = InactivityTimer(phone) { phone.nowMs }
    private var stops = 0

    private fun start(minutes: Int = LIMIT) = timer.start(minutes) { stops++ }

    private fun use(): AutoCloseable = checkNotNull(timer.begin())

    @Test
    fun `an unused server stops once, when the time is up and not before`() {
        start()

        phone.passMinutes(LIMIT - 1)
        assertEquals(0, stops)

        phone.passMinutes(1)
        assertEquals(1, stops)

        phone.passMinutes(LIMIT * 3)
        assertEquals(1, stops)
        assertNull(phone.pendingInMinutes)
    }

    @Test
    fun `the time restarts when a use ends`() {
        start()
        phone.passMinutes(20)
        use().close()

        phone.passMinutes(LIMIT - 1)
        assertEquals(0, stops)

        phone.passMinutes(1)
        assertEquals(1, stops)
    }

    @Test
    fun `nothing stops the server while something is in use, however long`() {
        start()
        val command = use()

        phone.passMinutes(LIMIT * 5)
        assertEquals(0, stops)
        assertNull(phone.pendingInMinutes)

        command.close()
        assertEquals(LIMIT.toLong(), phone.pendingInMinutes)
        phone.passMinutes(LIMIT)
        assertEquals(1, stops)
    }

    @Test
    fun `the time starts when the last of several uses ends`() {
        start()
        val command = use()
        val call = use()
        call.close()
        phone.passMinutes(LIMIT * 2)
        assertEquals(0, stops)

        val lastCall = use()
        command.close()
        phone.passMinutes(LIMIT * 2)
        assertEquals(0, stops)

        lastCall.close()
        phone.passMinutes(LIMIT)
        assertEquals(1, stops)
    }

    @Test
    fun `closing a use twice counts once`() {
        start()
        val command = use()
        val call = use()

        call.close()
        call.close()

        phone.passMinutes(LIMIT * 2)
        assertEquals(0, stops)
        command.close()
    }

    @Test
    fun `uses do not touch the pending alarm`() {
        start()

        repeat(100) { use().close() }

        assertEquals(1, phone.sets)
    }

    @Test
    fun `a use after the time is up, with the alarm late, is refused and stops the server`() {
        start()
        phone.dozing = true
        phone.passMinutes(LIMIT + 1)
        assertEquals(0, stops)

        assertNull(timer.begin())
        assertEquals(1, stops)

        // Stopping: everything else is refused too, and the late alarm changes nothing
        assertNull(timer.begin())
        phone.deliverDue()
        assertEquals(1, stops)
        assertNull(phone.pendingInMinutes)
    }

    @Test
    fun `the uses are refused once the alarm stopped the server, until a new start`() {
        start()
        phone.passMinutes(LIMIT)
        assertNull(timer.begin())

        timer.stop()
        start()

        assertNotNull(timer.begin())
    }

    @Test
    fun `with the auto-stop off nothing is watched and nothing is refused`() {
        start(minutes = 0)

        phone.passMinutes(LIMIT * 10)
        use().close()

        assertEquals(0, stops)
        assertEquals(0, phone.sets)
    }

    @Test
    fun `a stopped server is not watched, whatever still ends`() {
        start()
        val call = use()

        timer.stop()
        call.close()
        phone.passMinutes(LIMIT * 2)

        assertEquals(0, stops)
        assertNull(phone.pendingInMinutes)
    }

    @Test
    fun `a use left over from before a restart does not count for the new server`() {
        start()
        val old = use()
        timer.stop()
        start()
        val current = use()

        old.close()
        phone.passMinutes(LIMIT * 2)
        assertEquals(0, stops)

        current.close()
        phone.passMinutes(LIMIT)
        assertEquals(1, stops)
    }

    @Test
    fun `the largest number of minutes adb can set does not overflow`() {
        start(minutes = Int.MAX_VALUE)

        phone.passMinutes(LIMIT)

        assertEquals(0, stops)
        assertEquals(Int.MAX_VALUE.toLong() - LIMIT, phone.pendingInMinutes)
    }

    private companion object {
        const val LIMIT = 30
        const val MINUTE_MS = 60_000L
    }
}
