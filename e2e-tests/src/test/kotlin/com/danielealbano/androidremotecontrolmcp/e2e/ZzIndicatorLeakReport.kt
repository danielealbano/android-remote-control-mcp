package com.danielealbano.androidremotecontrolmcp.e2e

import com.danielealbano.androidremotecontrolmcp.e2e.AndroidContainerSetup.execAdb
import org.junit.jupiter.api.Test
import java.io.File

/** Investigation only (never merged): runs last and saves the indicator's lifecycle log and the window list. */
class ZzIndicatorLeakReport {
    @Test
    fun `report the indicator windows`() {
        val out = File("build/reports/tests/indicatorleak").apply { mkdirs() }
        val log = runCatching { execAdb("logcat", "-d", "-v", "threadtime", "-s", "IndicatorDebug:*") }.getOrElse { "$it" }
        File(out, "indicator-logcat.txt").writeText(log)
        val crash = runCatching { execAdb("logcat", "-d", "-b", "crash") }.getOrElse { "$it" }
        File(out, "crash-logcat.txt").writeText(crash)
        val windows = runCatching { execAdb("shell", "dumpsys", "window", "windows") }.getOrElse { "$it" }
        File(out, "windows.txt").writeText(windows)
        fun count(text: String) = Regex(Regex.escape(text)).findAll(log).count()
        println(
            "[LEAKCHECK] final: attachAdded=${count("added=true")} attachFailed=${count("added=false")} " +
                "removed=${count("removed=true")} removeFailed=${count("removed=false")} " +
                "connects=${count("SERVICE CONNECTED")} destroys=${count("SERVICE DESTROY")} " +
                "unbinds=${count("SERVICE UNBIND")} connectWithPrevious=${Regex("CONNECT win=\\d+ enabled=\\w+ previous=\\d").findAll(log).count()}",
        )
    }
}
