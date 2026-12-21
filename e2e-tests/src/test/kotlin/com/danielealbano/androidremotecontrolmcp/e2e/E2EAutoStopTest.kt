package com.danielealbano.androidremotecontrolmcp.e2e

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * E2E test: the auto-stop after inactivity, set over adb to one minute, a time the slider does not offer. A command
 * running in the background keeps the server up past it, the server stops by itself one minute after the command
 * ended and tells the user, and it starts again on request.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class E2EAutoStopTest {
    private val baseUrl = SharedAndroidContainer.mcpServerUrl

    @BeforeAll
    fun setUp() {
        ShellE2E.grantNotifications()
        AndroidContainerSetup.stopMcpServer(baseUrl)
        setAutoStop(1)
        StorageE2E.restartServerAndRefreshClient()
    }

    @AfterAll
    fun restoreDefaults() {
        setAutoStop(0)
        if (isUp()) AndroidContainerSetup.stopMcpServer(baseUrl)
        StorageE2E.restartServerAndRefreshClient()
    }

    @Test
    @Order(1)
    fun `the server stops one minute after the last command ended, and not while it runs`() =
        runBlocking<Unit> {
            val startedAt = System.currentTimeMillis()
            val process = ShellE2E.call("shell_start", ShellE2E.run("sleep $COMMAND_SECONDS"))
            assertTrue(process.getValue("process_id").jsonPrimitive.int > 0)

            sleepUntil(startedAt + (COMMAND_SECONDS - MARGIN_SECONDS) * MILLIS)
            assertTrue(isUp(), "a running command must keep the server up")

            // Longer than a minute after the start of the command, and shorter than a minute after its end
            sleepUntil(startedAt + (COMMAND_SECONDS + LIMIT_SECONDS - MARGIN_SECONDS) * MILLIS)
            assertTrue(isUp(), "the time starts again when the command ends")

            val deadline = startedAt + (COMMAND_SECONDS + LIMIT_SECONDS + STOP_SLACK_SECONDS) * MILLIS
            while (isUp() && System.currentTimeMillis() < deadline) Thread.sleep(MILLIS)
            assertFalse(isUp(), "the server must have stopped by itself")
            AndroidContainerSetup.awaitArcTunnel(timeoutMs = STATUS_TIMEOUT_MS) { it.server == "Stopped" }
            assertTrue(isNotificationShown(), "the user must be told")
        }

    @Test
    @Order(2)
    fun `the server starts again on request, and the notification goes away`() {
        AndroidContainerSetup.startMcpServer()

        AndroidContainerSetup.waitForServerReady(baseUrl)
        assertFalse(isNotificationShown())
    }

    private fun setAutoStop(minutes: Int) {
        AndroidContainerSetup.execAdb(
            "shell",
            "am",
            "broadcast",
            "-a",
            "$ADB_PACKAGE.ADB_CONFIGURE",
            "-n",
            "${AndroidContainerSetup.APP_PACKAGE}/$ADB_PACKAGE.services.mcp.AdbConfigReceiver",
            "--ei",
            "auto_stop_after_inactivity_minutes",
            "$minutes",
        )
        Thread.sleep(CONFIGURE_WAIT_MS)
    }

    private fun isNotificationShown(): Boolean =
        AndroidContainerSetup
            .execAdb("shell", "dumpsys", "notification", "--noredact")
            .contains("MCP Server Stopped")

    /** Whether the server answers its health check, which is no use of it. */
    private fun isUp(): Boolean {
        val conn = URI("$baseUrl/health").toURL().openConnection() as HttpURLConnection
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

    private fun sleepUntil(timeMs: Long) = Thread.sleep(maxOf(0, timeMs - System.currentTimeMillis()))

    private companion object {
        const val ADB_PACKAGE = "com.danielealbano.androidremotecontrolmcp"
        const val LIMIT_SECONDS = 60L
        const val COMMAND_SECONDS = 75L
        const val MARGIN_SECONDS = 8L
        const val STOP_SLACK_SECONDS = 25L
        const val MILLIS = 1_000L
        const val CONFIGURE_WAIT_MS = 3_000L
        const val HTTP_TIMEOUT_MS = 2_000
        const val STATUS_TIMEOUT_MS = 30_000L
    }
}
