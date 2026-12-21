package com.danielealbano.androidremotecontrolmcp.testutil

import com.danielealbano.androidremotecontrolmcp.mcp.ServerActivity
import java.util.concurrent.atomic.AtomicInteger

/** A [ServerActivity] that counts the uses begun and the ones still open, and refuses them when [refusing]. */
class RecordingServerActivity(
    private val refusing: Boolean = false,
) : ServerActivity {
    private val begunCount = AtomicInteger()
    private val openCount = AtomicInteger()

    val begun: Int
        get() = begunCount.get()

    val open: Int
        get() = openCount.get()

    override fun begin(): AutoCloseable? {
        if (refusing) return null
        begunCount.incrementAndGet()
        openCount.incrementAndGet()
        return AutoCloseable { openCount.decrementAndGet() }
    }
}
