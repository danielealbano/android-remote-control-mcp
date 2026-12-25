package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.McpApplication
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.MainActivity
import com.danielealbano.androidremotecontrolmcp.utils.autoStopText

/** The silent notification that says the server stopped by itself because it was not used. */
object InactivityStopNotifier {
    const val NOTIFICATION_ID = 1008
    private const val REQUEST_CODE = 8

    /** Says that the server stopped after [limitMinutes] without use. No-op without the notifications permission. */
    fun post(
        context: Context,
        limitMinutes: Int,
    ) = post(context, limitMinutes, Build.VERSION.SDK_INT)

    /** Version-parameterized form of [post] so tests run both SDK branches on the JVM. */
    internal fun post(
        context: Context,
        limitMinutes: Int,
        sdkInt: Int,
    ) {
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                REQUEST_CODE,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val limit = autoStopText(limitMinutes).resolve(context.resources)
        val body = context.getString(R.string.notification_auto_stop_body, limit)
        val notification =
            NotificationCompat
                .Builder(context, McpApplication.MCP_SERVER_CHANNEL_ID)
                .setContentTitle(context.getString(R.string.notification_auto_stop_title))
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setSmallIcon(R.drawable.ic_notification)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    /** Removes the notification, if any: the server runs again. */
    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
