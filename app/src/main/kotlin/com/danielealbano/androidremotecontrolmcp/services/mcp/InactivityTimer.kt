package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.content.Context
import android.os.SystemClock
import com.danielealbano.androidremotecontrolmcp.mcp.ServerActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val MILLIS_PER_MINUTE = 60_000L

/**
 * Tells when the running server was not used for the time the user set. The time restarts when the last use ends, and
 * does not run while anything is in use.
 *
 * At most one alarm is pending: a use does not move it, so a tool call costs no call to Android. An alarm that finds
 * the server used meanwhile sets the next one for the time left, or leaves that to the end of the running use. Android
 * may deliver the alarm late (see [SystemWakeAlarm]), so the first use after the time is up is refused too, and ends
 * the watch like the alarm does.
 */
@Singleton
class InactivityTimer internal constructor(
    private val alarm: WakeAlarm,
    private val elapsedMs: () -> Long,
) : ServerActivity {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(SystemWakeAlarm(context), SystemClock::elapsedRealtime)

    private class Watch(
        val limitMs: Long,
        var unusedSinceMs: Long,
        val onInactive: () -> Unit,
    ) {
        var uses = 0
        var alarmPending = false
        var over = false

        val deadlineMs: Long
            get() = unusedSinceMs + limitMs
    }

    private inner class Use(
        private val of: Watch,
    ) : AutoCloseable {
        private var closed = false

        override fun close() {
            synchronized(lock) {
                if (!closed) {
                    closed = true
                    of.uses--
                    if (of.uses == 0) {
                        of.unusedSinceMs = elapsedMs()
                        if (of === watch && !of.alarmPending) setAlarm(of)
                    }
                }
            }
        }
    }

    private val lock = Any()
    private var watch: Watch? = null

    /**
     * Watches the server from now on, and calls [onInactive] once, on any thread, when it was not used for
     * [limitMinutes]; 0 watches nothing.
     */
    fun start(
        limitMinutes: Int,
        onInactive: () -> Unit,
    ) {
        synchronized(lock) {
            alarm.cancel()
            watch =
                if (limitMinutes > 0) {
                    Watch(limitMinutes * MILLIS_PER_MINUTE, elapsedMs(), onInactive).also(::setAlarm)
                } else {
                    null
                }
        }
    }

    /** Stops watching; uses still open then count for nothing. */
    fun stop() {
        synchronized(lock) {
            watch = null
            alarm.cancel()
        }
    }

    override fun begin(): AutoCloseable? {
        var ended: Watch? = null
        val use =
            synchronized(lock) {
                val current = watch
                when {
                    current == null -> {
                        ServerActivity.NONE.begin()
                    }

                    current.over -> {
                        null
                    }

                    endIfUnused(current) -> {
                        ended = current
                        null
                    }

                    else -> {
                        current.uses++
                        Use(current)
                    }
                }
            }
        ended?.onInactive?.invoke()
        return use
    }

    private fun onAlarm(of: Watch) {
        val ended =
            synchronized(lock) {
                of.alarmPending = false
                val ended = of === watch && endIfUnused(of)
                // Used since the alarm was set, and not now: a use still running sets the next alarm when it ends
                if (of === watch && !of.over && of.uses == 0) setAlarm(of)
                ended
            }
        if (ended) of.onInactive()
    }

    /** Ends [of] when its time is up; false when it is not, or was already ended. Called with [lock] held. */
    private fun endIfUnused(of: Watch): Boolean {
        if (of.over || of.uses > 0 || elapsedMs() < of.deadlineMs) return false
        of.over = true
        return true
    }

    private fun setAlarm(of: Watch) {
        of.alarmPending = true
        alarm.set(of.deadlineMs) { onAlarm(of) }
    }
}
