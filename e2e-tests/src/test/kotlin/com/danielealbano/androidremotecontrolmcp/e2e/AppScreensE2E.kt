package com.danielealbano.androidremotecontrolmcp.e2e

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** Auto-start on app open in the E2E tests: the setting, the state of the app's main screen, the server's health. */
object AppScreensE2E {
    const val STOPPED = "STOPPED"
    const val RESUMED = "RESUMED"
    const val SETTLE_MS = 5_000L

    private const val ADB_PACKAGE = "com.danielealbano.androidremotecontrolmcp"
    private const val CONFIGURE_WAIT_MS = 3_000L
    private const val WAIT_MS = 20_000L
    private const val POLL_MS = 500L
    private const val HTTP_TIMEOUT_MS = 2_000
    private val STATE = Regex("\\bstate=([A-Z_]+)")

    fun setAutoStartOnAppOpen(enabled: Boolean) {
        AndroidContainerSetup.execAdb(
            "shell",
            "am",
            "broadcast",
            "-a",
            "$ADB_PACKAGE.ADB_CONFIGURE",
            "-n",
            "${AndroidContainerSetup.APP_PACKAGE}/$ADB_PACKAGE.services.mcp.AdbConfigReceiver",
            "--ez",
            "auto_start_on_app_open",
            "$enabled",
        )
        Thread.sleep(CONFIGURE_WAIT_MS)
    }

    /** The state Android reports for the app's main screen (RESUMED, STOPPED, ...), from its activity record. */
    fun mainScreenState(): String? {
        val lines = AndroidContainerSetup.execAdb("shell", "dumpsys", "activity", "activities").lines()
        val record = lines.indexOfFirst { "Hist" in it && AndroidContainerSetup.MAIN_COMPONENT in it }
        if (record < 0) return null
        return lines
            .drop(record + 1)
            .firstNotNullOfOrNull { STATE.find(it) }
            ?.groupValues
            ?.get(1)
    }

    fun awaitMainScreenState(state: String) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (mainScreenState() != state && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        assertEquals(state, mainScreenState(), "the app's main screen must be $state")
    }

    /** Stops the server with the broadcast alone, which brings no screen of the app forward, and waits for it. */
    fun stopServerInPlace() {
        AndroidContainerSetup.execAdb(
            "shell",
            "am",
            "broadcast",
            "-a",
            AndroidContainerSetup.E2E_STOP_ACTION,
            "-n",
            AndroidContainerSetup.E2E_RECEIVER_COMPONENT,
        )
        awaitDown()
    }

    fun awaitDown() {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (isUp() && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        assertFalse(isUp(), "the server must have stopped")
    }

    /** Whether the server answers its health check, which is no use of it. */
    fun isUp(): Boolean {
        val conn = URI("${SharedAndroidContainer.mcpServerUrl}/health").toURL().openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = HTTP_TIMEOUT_MS
            conn.readTimeout = HTTP_TIMEOUT_MS
            conn.responseCode == HttpURLConnection.HTTP_OK
        } catch (_: IOException) {
            false
        } finally {
            conn.disconnect()
        }
    }
}
