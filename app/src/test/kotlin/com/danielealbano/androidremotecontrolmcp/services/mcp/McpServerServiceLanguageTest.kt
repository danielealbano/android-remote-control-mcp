package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** The server's ongoing notification follows the user's languages while the server is started, and only then. */
@DisplayName("McpServerService languages")
class McpServerServiceLanguageTest {
    private val notification = mockk<Notification>()

    @BeforeEach
    fun setUp() {
        mockkConstructor(NotificationCompat.Builder::class)
        every { anyConstructed<NotificationCompat.Builder>().build() } returns notification
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun configurationIn(languageTags: String): Configuration {
        val locales = mockk<LocaleList> { every { toLanguageTags() } returns languageTags }
        return mockk { every { getLocales() } returns locales }
    }

    private fun intent(action: String) = mockk<Intent> { every { this@mockk.action } returns action }

    // Every dependency a start, a stop or a teardown touches, as relaxed mocks
    private fun service(): McpServerService =
        McpServerService().apply {
            settingsRepository = mockk(relaxed = true)
            certificateManager = mockk(relaxed = true)
            tunnelManager = mockk(relaxed = true)
            toolRegistration = mockk(relaxed = true)
            inFlightToolCalls = mockk(relaxed = true)
            listenerRules = mockk(relaxed = true)
            screenStateSnapshotCache = mockk(relaxed = true)
            ephemeralFileLinkService = mockk(relaxed = true)
            jwtTokenService = mockk(relaxed = true)
            oauthClientRepository = mockk(relaxed = true)
            authorizationCodeStore = mockk(relaxed = true)
            approvalCoordinator = mockk(relaxed = true)
            geoIpResolver = mockk(relaxed = true)
            oauthHttpFetcher = mockk(relaxed = true)
            serverLogRepository = mockk(relaxed = true)
            privacyModeManager = mockk(relaxed = true)
            pseudonymStore = mockk(relaxed = true)
            nerCache = mockk(relaxed = true)
            shellLifecycle = mockk(relaxed = true)
            idempotencyStore = mockk(relaxed = true)
        }

    @Test
    fun `a start follows the languages, a stop stops following them, and a new start follows them again`() {
        val service = spyk(service())
        val configuration = configurationIn("en-US")
        val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
        every { service.resources } returns resources
        coEvery { service["startServer"]() } returns Unit

        service.onStartCommand(intent(McpServerService.ACTION_START), 0, 1)
        assertTrue(service.notificationLanguages.isRegistered)

        service.onStartCommand(intent(McpServerService.ACTION_STOP), 0, 2)
        assertFalse(service.notificationLanguages.isRegistered)

        service.onStartCommand(intent(McpServerService.ACTION_START), 0, 3)
        assertTrue(service.notificationLanguages.isRegistered)
    }

    @Test
    fun `a language change while started posts the ongoing notification again`() {
        val service = service()
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.resources.configuration } returns configurationIn("en-US")
        every { context.getSystemService(NotificationManager::class.java) } returns notificationManager
        service.notificationLanguages.register(context)

        service.notificationLanguages.onConfigurationChanged(configurationIn("en-US"))
        verify(exactly = 0) { notificationManager.notify(any(), any()) }

        service.notificationLanguages.onConfigurationChanged(configurationIn("it-IT"))
        verify(exactly = 1) { notificationManager.notify(McpServerService.NOTIFICATION_ID, notification) }
    }

    @Test
    fun `the teardown stops following the languages`() {
        mockkStatic(NotificationManagerCompat::class)
        every { NotificationManagerCompat.from(any()) } returns mockk(relaxed = true)
        val service = service()
        val context = mockk<Context>(relaxed = true)
        every { context.resources.configuration } returns configurationIn("it-IT")
        service.notificationLanguages.register(context)

        service.onDestroy()

        assertFalse(service.notificationLanguages.isRegistered)
    }
}
