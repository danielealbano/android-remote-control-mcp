package com.danielealbano.androidremotecontrolmcp.services.tunnel.arctunnel

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.McpApplication
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The notification for a problem the tunnel service's status page reports. */
interface ArcTunnelServiceAlerts {
    /** Whether the user would see the notification: not with the permission missing or its channel turned off. */
    fun canShow(): Boolean

    /** Posts or updates the notification, alerting only the first time. */
    fun show(problem: ArcTunnelServiceProblem)

    fun clear()
}

@Singleton
class ArcTunnelServiceAlertsImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ArcTunnelServiceAlerts {
        override fun canShow(): Boolean {
            val channel =
                NotificationManagerCompat
                    .from(context)
                    .getNotificationChannel(McpApplication.ARC_TUNNEL_STATUS_CHANNEL_ID)
            return PermissionUtils.isNotificationPermissionGranted(context) &&
                channel?.importance != NotificationManager.IMPORTANCE_NONE
        }

        override fun show(problem: ArcTunnelServiceProblem) = show(problem, Build.VERSION.SDK_INT)

        /** Version-parameterized form of [show] so tests run both SDK branches on the JVM. */
        internal fun show(
            problem: ArcTunnelServiceProblem,
            sdkInt: Int,
        ) {
            if (sdkInt >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val statusPage =
                Intent(Intent.ACTION_VIEW, Uri.parse(ArcTunnelStatusPage.PAGE_URL))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pendingIntent =
                PendingIntent.getActivity(
                    context,
                    REQUEST_CODE,
                    statusPage,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val body = body(problem)
            val notification =
                NotificationCompat
                    .Builder(context, McpApplication.ARC_TUNNEL_STATUS_CHANNEL_ID)
                    .setContentTitle(context.getString(R.string.server_arc_tunnel_status_title))
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setSmallIcon(R.drawable.ic_notification)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }

        override fun clear() {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }

        private fun body(problem: ArcTunnelServiceProblem): String = arcTunnelProblemText(problem, context.resources)

        companion object {
            /** Only a running tunnel session keeps it up, so a new process removes what a dead one left behind. */
            fun clearLeftover(context: Context) {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            }

            private const val NOTIFICATION_ID = 1007
            private const val REQUEST_CODE = 7
        }
    }
