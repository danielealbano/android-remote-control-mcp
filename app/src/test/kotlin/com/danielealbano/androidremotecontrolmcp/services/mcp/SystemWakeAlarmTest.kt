package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.AlarmManager
import android.content.Context
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SystemWakeAlarm")
class SystemWakeAlarmTest {
    private val alarmManager = mockk<AlarmManager>(relaxed = true)
    private val context =
        mockk<Context> { every { getSystemService(AlarmManager::class.java) } returns alarmManager }
    private val alarm = SystemWakeAlarm(context)

    @Test
    fun `sets an exact alarm that wakes the phone and calls back`() {
        val listener = slot<AlarmManager.OnAlarmListener>()
        var fired = 0

        alarm.set(AT_MS) { fired++ }

        verify(exactly = 1) {
            alarmManager.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, AT_MS, any(), capture(listener), any())
        }
        listener.captured.onAlarm()
        assertEquals(1, fired)
    }

    @Test
    fun `a new alarm replaces the pending one, and a cancel removes it once`() {
        val listeners = mutableListOf<AlarmManager.OnAlarmListener>()
        every { alarmManager.setExact(any(), any(), any(), capture(listeners), any()) } returns Unit

        alarm.set(AT_MS) {}
        alarm.set(AT_MS + 1) {}
        alarm.cancel()
        alarm.cancel()

        verifyOrder {
            alarmManager.setExact(any(), AT_MS, any(), listeners[0], any())
            alarmManager.cancel(listeners[0])
            alarmManager.setExact(any(), AT_MS + 1, any(), listeners[1], any())
            alarmManager.cancel(listeners[1])
        }
        verify(exactly = 2) { alarmManager.cancel(any<AlarmManager.OnAlarmListener>()) }
    }

    private companion object {
        const val AT_MS = 123_456L
    }
}
