package com.danielealbano.androidremotecontrolmcp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import io.mockk.EqMatcher
import io.mockk.MockKMatcherScope
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("McpNotificationChannels")
class McpNotificationChannelsTest {
    // Each category: its id, its name and description resources, its importance; as the app registered them before
    private val expected =
        listOf(
            Category(
                McpApplication.MCP_SERVER_CHANNEL_ID,
                R.string.notification_channel_mcp_server_name,
                R.string.notification_channel_mcp_server_description,
                NotificationManager.IMPORTANCE_LOW,
            ),
            Category(
                McpApplication.OAUTH_APPROVAL_CHANNEL_ID,
                R.string.notification_channel_oauth_approval_name,
                R.string.notification_channel_oauth_approval_description,
                NotificationManager.IMPORTANCE_HIGH,
            ),
            Category(
                McpApplication.ARC_TUNNEL_STATUS_CHANNEL_ID,
                R.string.notification_channel_arc_tunnel_status_name,
                R.string.notification_channel_arc_tunnel_status_description,
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
            Category(
                McpApplication.UPDATE_CHANNEL_ID,
                R.string.notification_channel_update_name,
                R.string.notification_channel_update_description,
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
            Category(
                McpApplication.ARC_TUNNEL_ALERT_CHANNEL_ID,
                R.string.notification_channel_arc_tunnel_alert_name,
                R.string.notification_channel_arc_tunnel_alert_description,
                NotificationManager.IMPORTANCE_HIGH,
            ),
            Category(
                McpApplication.ELEVATION_APPROVAL_CHANNEL_ID,
                R.string.notification_channel_elevation_approval_name,
                R.string.notification_channel_elevation_approval_description,
                NotificationManager.IMPORTANCE_HIGH,
            ),
            Category("event_channel_status", R.string.event_channel_name, null, NotificationManager.IMPORTANCE_LOW),
        )

    private data class Category(
        val id: String,
        val name: Int,
        val description: Int?,
        val importance: Int,
    )

    @Test
    fun `every category of the app is registered with its id, name, description and importance`() {
        mockkConstructor(NotificationChannel::class)
        try {
            val notificationManager = mockk<NotificationManager>(relaxed = true)
            val context =
                mockk<Context> {
                    every { getSystemService(NotificationManager::class.java) } returns notificationManager
                    every { getString(any()) } answers { "text of ${firstArg<Int>()}" }
                }
            // Only a channel made with the expected id, name and importance answers its id
            expected.forEach { category -> every { channelOf(category).id } returns category.id }
            val registered = mutableListOf<NotificationChannel>()

            McpNotificationChannels.createAll(context)

            verify { notificationManager.createNotificationChannel(capture(registered)) }
            assertEquals(expected.map { it.id }, registered.map { it.id })
            expected.forEach { category ->
                if (category.description != null) {
                    verify(exactly = 1) { channelOf(category).description = "text of ${category.description}" }
                } else {
                    verify(exactly = 0) { channelOf(category).description = any() }
                }
            }
        } finally {
            unmockkConstructor(NotificationChannel::class)
        }
    }

    private fun MockKMatcherScope.channelOf(category: Category) =
        constructedWith<NotificationChannel>(
            EqMatcher(category.id),
            EqMatcher("text of ${category.name}"),
            EqMatcher(category.importance),
        )
}
