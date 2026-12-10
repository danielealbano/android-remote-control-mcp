package com.danielealbano.androidremotecontrolmcp

import android.app.NotificationManager
import android.content.Context
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("McpNotificationChannels")
class McpNotificationChannelsTest {
    @Test
    fun `every category of the app is registered with its name and description in the context's language`() {
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        val context =
            mockk<Context> {
                every { getSystemService(NotificationManager::class.java) } returns notificationManager
                every { getString(any()) } returns "testo"
            }

        McpNotificationChannels.createAll(context)

        // The six categories of the app and the Event Channel's, which a stopped channel must also see renamed
        verify(exactly = 7) { notificationManager.createNotificationChannel(any()) }
        listOf(
            R.string.notification_channel_mcp_server_name,
            R.string.notification_channel_mcp_server_description,
            R.string.notification_channel_oauth_approval_name,
            R.string.notification_channel_oauth_approval_description,
            R.string.notification_channel_update_name,
            R.string.notification_channel_update_description,
            R.string.notification_channel_arc_tunnel_alert_name,
            R.string.notification_channel_arc_tunnel_alert_description,
            R.string.notification_channel_arc_tunnel_status_name,
            R.string.notification_channel_arc_tunnel_status_description,
            R.string.notification_channel_elevation_approval_name,
            R.string.notification_channel_elevation_approval_description,
            R.string.event_channel_name,
        ).forEach { verify { context.getString(it) } }
    }
}
