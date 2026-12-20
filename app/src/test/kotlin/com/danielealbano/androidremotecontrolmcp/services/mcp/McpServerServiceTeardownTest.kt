package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.Notification
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.mcp.ListenerSettingsCheck
import com.danielealbano.androidremotecontrolmcp.mcp.McpListenerRules
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CalendarPermissions
import com.danielealbano.androidremotecontrolmcp.utils.CallsPermissions
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** The tool-call indicator's window goes away whenever no server runs: after a stop and after a failed start. */
@DisplayName("McpServerService teardown")
class McpServerServiceTeardownTest {
    @BeforeEach
    fun setUp() {
        mockkStatic(NotificationManagerCompat::class)
        every { NotificationManagerCompat.from(any()) } returns mockk(relaxed = true)
        mockkConstructor(NotificationCompat.Builder::class)
        every { anyConstructed<NotificationCompat.Builder>().build() } returns mockk<Notification>()
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    @Test
    fun `the teardown turns the tool-call indicator off`() {
        val registration = mockk<McpToolRegistration>(relaxed = true)
        val service = relaxedMcpServerService().apply { toolRegistration = registration }

        service.onDestroy()

        verify(exactly = 1) { registration.releaseToolCallIndicator() }
    }

    @Test
    fun `a failed start turns the tool-call indicator off`() {
        val registration = mockk<McpToolRegistration>(relaxed = true)
        val settings =
            mockk<SettingsRepository>(relaxed = true) {
                coEvery { getServerConfig() } throws IllegalStateException("cannot read the settings")
            }
        // Stubbed and verified on these references: going through the spy would stub a child mock instead
        val service =
            spyk(
                relaxedMcpServerService().apply {
                    toolRegistration = registration
                    settingsRepository = settings
                },
            )
        val locales = mockk<LocaleList> { every { toLanguageTags() } returns "en-US" }
        val configuration = mockk<Configuration> { every { getLocales() } returns locales }
        val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
        every { service.resources } returns resources
        val start = mockk<Intent> { every { action } returns McpServerService.ACTION_START }

        try {
            service.onStartCommand(start, 0, 1)

            verify(timeout = START_TIMEOUT_MS) { registration.releaseToolCallIndicator() }
        } finally {
            // Waits for the start to end and leaves the shared status at Stopped for the next tests, even on a failure
            service.onDestroy()
        }
    }

    @Test
    fun `a start the teardown cancelled while it was busy never turns the indicator on`() {
        val busy = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        // The permission checks of the start, which the relaxed service cannot answer: nothing may throw before
        // the registration, so only the cancellation can keep the start from turning the indicator on
        mockkObject(PermissionUtils, CallsPermissions, CalendarPermissions, AppListPermissions)
        every { PermissionUtils.isCameraPermissionGranted(any()) } returns false
        every { PermissionUtils.isMicrophonePermissionGranted(any()) } returns false
        every { PermissionUtils.isLocationPermissionGranted(any()) } returns false
        every { PermissionUtils.isNotificationListenerEnabled(any(), any()) } returns false
        every { PermissionUtils.isContactsPermissionGranted(any()) } returns false
        every { CallsPermissions.isCallsPermissionGranted(any()) } returns false
        every { CallsPermissions.isCallingSupported(any()) } returns false
        every { CalendarPermissions.isCalendarPermissionGranted(any()) } returns false
        every { AppListPermissions.status(any()) } returns AppListPermissions.Status.NOT_REQUIRED
        val registration = mockk<McpToolRegistration>(relaxed = true)
        // The start's coroutine, to release it only once the teardown has cancelled it
        val startJob = AtomicReference<Job?>()
        val settings =
            mockk<SettingsRepository>(relaxed = true) {
                coEvery { getServerConfig() } coAnswers {
                    startJob.set(currentCoroutineContext()[Job])
                    ServerConfig()
                }
            }
        // Blocks the start in code that does not check for cancellation, as a slow step would
        val rules =
            mockk<McpListenerRules>(relaxed = true) {
                every { check(any()) } answers {
                    busy.countDown()
                    goOn.await()
                    ListenerSettingsCheck()
                }
            }
        val service =
            spyk(
                relaxedMcpServerService().apply {
                    toolRegistration = registration
                    settingsRepository = settings
                    listenerRules = rules
                },
            )
        val locales = mockk<LocaleList> { every { toLanguageTags() } returns "en-US" }
        val configuration = mockk<Configuration> { every { getLocales() } returns locales }
        val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
        every { service.resources } returns resources
        val start = mockk<Intent> { every { action } returns McpServerService.ACTION_START }
        service.onStartCommand(start, 0, 1)
        assertTrue(busy.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS))
        // Lets the start go on once the teardown below has cancelled it (a bounded wait: never forever)
        thread {
            val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
            while (startJob.get()?.isCancelled != true && System.currentTimeMillis() < deadline) {
                Thread.sleep(POLL_MS)
            }
            goOn.countDown()
        }

        service.onDestroy()

        verify(exactly = 0) { registration.registerAll(any(), any(), any(), any(), any(), any()) }
    }

    private companion object {
        const val START_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
