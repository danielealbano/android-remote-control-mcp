package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.app.Notification
import android.content.Context
import android.content.Intent
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("McpServerService languages")
class McpServerServiceLanguageTest {
    @Test
    fun `stopping the server stops posting its notification again on a language change`() {
        val service = spyk(McpServerService())
        service.settingsRepository = mockk<SettingsRepository>(relaxed = true)
        every { service["createNotification"]() } returns mockk<Notification>()
        val context = mockk<Context>(relaxed = true)
        every {
            context.resources.configuration.locales
                .toLanguageTags()
        } returns "it-IT"
        service.notificationLanguages.register(context)
        assertTrue(service.notificationLanguages.isRegistered)

        service.onStartCommand(mockk<Intent> { every { action } returns McpServerService.ACTION_STOP }, 0, 1)

        assertFalse(service.notificationLanguages.isRegistered)
    }
}
