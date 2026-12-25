package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.AlarmManager
import android.content.Context
import android.os.Handler
import android.os.Looper

/** One alarm that wakes the phone, unlike a coroutine's delay, whose clock stops while the phone sleeps. */
internal interface WakeAlarm {
    /** Calls [onAlarm] on the main thread when `SystemClock.elapsedRealtime()` reaches [atElapsedMs]. */
    fun set(
        atElapsedMs: Long,
        onAlarm: () -> Unit,
    )

    fun cancel()
}

/**
 * An exact alarm delivered to a listener, which needs no exact alarm permission. In deep Doze Android delivers it on
 * time only when the app is exempt from battery optimization, otherwise in the next maintenance window.
 */
internal class SystemWakeAlarm(
    context: Context,
) : WakeAlarm {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private var listener: AlarmManager.OnAlarmListener? = null

    override fun set(
        atElapsedMs: Long,
        onAlarm: () -> Unit,
    ) {
        cancel()
        val listener = AlarmManager.OnAlarmListener { onAlarm() }
        this.listener = listener
        alarmManager.setExact(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            atElapsedMs,
            TAG,
            listener,
            Handler(Looper.getMainLooper()),
        )
    }

    override fun cancel() {
        listener?.let(alarmManager::cancel)
        listener = null
    }

    private companion object {
        const val TAG = "MCP:Inactivity"
    }
}
