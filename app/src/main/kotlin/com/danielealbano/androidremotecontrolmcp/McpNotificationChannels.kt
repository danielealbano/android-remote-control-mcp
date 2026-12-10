package com.danielealbano.androidremotecontrolmcp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.services.channel.EventChannelService

/**
 * The notification categories of the app, as Android Settings lists them. Registering them again renames them:
 * Android keeps their names and descriptions in the language they were registered in.
 */
object McpNotificationChannels {
    /** A notification category: its id, its name and description, and how much its notifications interrupt. */
    private data class Category(
        val id: String,
        @StringRes val name: Int,
        @StringRes val description: Int?,
        val importance: Int,
    )

    private val CATEGORIES =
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
            // Registered here too, so a stopped Event Channel's category is renamed on a language change
            Category(
                EventChannelService.NOTIFICATION_CHANNEL_ID,
                R.string.event_channel_name,
                null,
                NotificationManager.IMPORTANCE_LOW,
            ),
        )

    /** Registers every category of the app in the language of [context]; idempotent. */
    fun createAll(context: Context) {
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        CATEGORIES.forEach { category ->
            val channel = NotificationChannel(category.id, context.getString(category.name), category.importance)
            category.description?.let { channel.description = context.getString(it) }
            notificationManager.createNotificationChannel(channel)
        }
    }
}
