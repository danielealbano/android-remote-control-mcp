package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.Notification
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.mcp.ListenerSettingsCheck
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerLogRepository
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CalendarPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

/** The server watches its use while it runs, and stops itself like the Stop button does when nobody uses it. */
@DisplayName("McpServerService auto-stop")
class McpServerServiceInactivityTest {
    private val log = RecordingServerLogRepository()
    private val timer = mockk<InactivityTimer>(relaxed = true)
    private val settings = mockk<SettingsRepository>(relaxed = true)
    private lateinit var service: McpServerService

    @BeforeEach
    fun setUp() {
        mockkStatic(NotificationManagerCompat::class)
        every { NotificationManagerCompat.from(any()) } returns mockk(relaxed = true)
        mockkConstructor(NotificationCompat.Builder::class)
        every { anyConstructed<NotificationCompat.Builder>().build() } returns mockk<Notification>()
        mockkObject(InactivityStopNotifier)
        every { InactivityStopNotifier.post(any(), any()) } just runs
        service =
            spyk(
                relaxedMcpServerService().apply {
                    settingsRepository = settings
                    serverLogRepository = log
                    inactivityTimer = timer
                },
            )
        val locales = mockk<LocaleList> { every { toLanguageTags() } returns "en-US" }
        val configuration = mockk<Configuration> { every { getLocales() } returns locales }
        val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
        every { service.resources } returns resources
        every { service.mainExecutor } returns Executor { it.run() }
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun send(action: String) {
        val intent = mockk<Intent> { every { this@mockk.action } returns action }
        service.onStartCommand(intent, 0, 1)
    }

    private fun autoStopEntries(): List<String> {
        val messages = log.ofType(ServerLogEntry.Type.SERVER).map { it.message }
        return messages.filter { it.contains("after inactivity") }
    }

    @Test
    fun `an unused server stops for good and says why`() {
        coEvery { service["startServer"]() } returns Unit
        send(McpServerService.ACTION_START)

        service.stopAfterInactivity(30)

        assertEquals(listOf("Stopping the server after inactivity (limit: 30 minutes)"), autoStopEntries())
        verify(exactly = 1) { InactivityStopNotifier.post(any(), 30) }
        coVerify(exactly = 1) { settings.updateServerRunning(false) }
        verify(exactly = 1) { service.stopSelf() }
    }

    @Test
    fun `a server the user stopped meanwhile is not stopped again`() {
        coEvery { service["startServer"]() } returns Unit
        send(McpServerService.ACTION_START)
        send(McpServerService.ACTION_STOP)

        service.stopAfterInactivity(30)

        assertTrue(autoStopEntries().isEmpty())
        verify(exactly = 0) { InactivityStopNotifier.post(any(), any()) }
        verify(exactly = 1) { service.stopSelf() }
    }

    @Test
    fun `a service that is already destroyed does nothing`() {
        coEvery { service["startServer"]() } returns Unit
        send(McpServerService.ACTION_START)
        service.onDestroy()

        service.stopAfterInactivity(30)

        assertTrue(autoStopEntries().isEmpty())
        verify(exactly = 0) { service.stopSelf() }
        coVerify(exactly = 0) { settings.updateServerRunning(false) }
    }

    @Test
    fun `a start watches the use for the time the user set, and the watch ends with the server`() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        coEvery { settings.getServerConfig() } returns
            ServerConfig(port = port, oauthEnabled = false, autoStopAfterInactivityMinutes = 45)
        mockPermissions()
        every { service.listenerRules.check(any()) } returns ListenerSettingsCheck()
        every { service.listenerRules.tunnelListenerPort(any()) } returns null
        val onInactive = slot<() -> Unit>()

        send(McpServerService.ACTION_START)
        try {
            verify(timeout = START_TIMEOUT_MS) { timer.start(45, capture(onInactive)) }
            onInactive.captured()
            verify(exactly = 1) { InactivityStopNotifier.post(any(), 45) }
            verify(exactly = 1) { service.stopSelf() }
        } finally {
            service.onDestroy()
        }

        val shell = service.shellLifecycle
        verifyOrder {
            shell.onServerStop()
            timer.stop()
        }
    }

    @Test
    fun `a failed start watches nothing`() {
        coEvery { settings.getServerConfig() } throws IllegalStateException("cannot read the settings")

        send(McpServerService.ACTION_START)
        try {
            verify(timeout = START_TIMEOUT_MS) { timer.stop() }
            verify(exactly = 0) { timer.start(any(), any()) }
        } finally {
            service.onDestroy()
        }
    }

    private fun mockPermissions() {
        mockkObject(PermissionUtils, CallsPermissions, CalendarPermissions, SmsPermissions, AppListPermissions)
        every { PermissionUtils.isCameraPermissionGranted(any()) } returns false
        every { PermissionUtils.isMicrophonePermissionGranted(any()) } returns false
        every { PermissionUtils.isLocationPermissionGranted(any()) } returns false
        every { PermissionUtils.isNotificationListenerEnabled(any(), any()) } returns false
        every { PermissionUtils.isContactsPermissionGranted(any()) } returns false
        every { CallsPermissions.isCallsPermissionGranted(any()) } returns false
        every { CallsPermissions.isCallingSupported(any()) } returns false
        every { SmsPermissions.isGranted(any()) } returns false
        every { SmsPermissions.isMessagingSupported(any()) } returns false
        every { CalendarPermissions.isCalendarPermissionGranted(any()) } returns false
        every { AppListPermissions.status(any()) } returns AppListPermissions.Status.NOT_REQUIRED
    }

    private companion object {
        const val START_TIMEOUT_MS = 10_000L
    }
}
