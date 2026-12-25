package com.danielealbano.androidremotecontrolmcp.services.tunnel.arctunnel

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.icu.text.ListFormatter
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.McpApplication
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.NotificationPermissions
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import io.mockk.EqMatcher
import io.mockk.MockKMatcherScope
import io.mockk.OfTypeMatcher
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("ArcTunnelServiceAlertsImpl")
class ArcTunnelServiceAlertsImplTest {
    private val resources = mockk<Resources>()
    private val listFormatter = mockk<ListFormatter>()
    private val context =
        mockk<Context>(relaxed = true) { every { resources } returns this@ArcTunnelServiceAlertsImplTest.resources }
    private val manager = mockk<NotificationManagerCompat>(relaxed = true)
    private val notification = mockk<Notification>(relaxed = true)
    private val channel = mockk<NotificationChannel>()
    private val statusPageIntent = mockk<Intent>(relaxed = true)
    private val tap = mockk<PendingIntent>(relaxed = true)
    private val alerts = ArcTunnelServiceAlertsImpl(context)

    @BeforeEach
    fun setUp() {
        mockkStatic(NotificationManagerCompat::class, PendingIntent::class, Uri::class, ContextCompat::class)
        mockkObject(PermissionUtils, NotificationPermissions)
        every { NotificationPermissions.granted(any()) } returns true
        mockkStatic(ListFormatter::class)
        every { ListFormatter.getInstance(any<Locale>()) } returns listFormatter
        every { listFormatter.format(listOf("Tunnels", "Database")) } returns "Tunnels, Database"
        mockkConstructor(NotificationCompat.Builder::class, NotificationCompat.BigTextStyle::class, Intent::class)
        every { NotificationManagerCompat.from(any()) } returns manager
        every { manager.getNotificationChannel(McpApplication.ARC_TUNNEL_STATUS_CHANNEL_ID) } returns channel
        every { channel.importance } returns NotificationManager.IMPORTANCE_DEFAULT
        every { Uri.parse(ArcTunnelStatusPage.PAGE_URL) } returns mockk(relaxed = true)
        every { viewStatusPage().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) } returns statusPageIntent
        every { PendingIntent.getActivity(context, any(), statusPageIntent, IMMUTABLE_UPDATE) } returns tap
        every { anyConstructed<NotificationCompat.Builder>().build() } returns notification
        every { statusChannelBuilder().build() } returns notification
        every { context.getString(R.string.server_arc_tunnel_status_title) } returns "Title"
        every { resources.configuration } returns
            mockk { every { locales } returns mockk { every { get(0) } returns Locale.ITALIAN } }
        every { resources.getString(R.string.arc_tunnel_state_degraded) } returns "degradato"
        every { resources.getString(R.string.server_arc_tunnel_status_body, *anyVararg()) } returns "Generic"
        every { resources.getString(R.string.server_arc_tunnel_status_body_affected, *anyVararg()) } returns "Affected"
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private fun permission(granted: Boolean) {
        every { NotificationPermissions.granted(any()) } returns granted
        every { ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) } returns
            if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }

    /** The builder for the status channel; MockK routes a construction only to matchers known beforehand. */
    private fun MockKMatcherScope.statusChannelBuilder(): NotificationCompat.Builder =
        constructedWith(
            OfTypeMatcher<Context>(Context::class),
            EqMatcher(McpApplication.ARC_TUNNEL_STATUS_CHANNEL_ID),
        )

    /** Only the status page's address parses to a [Uri] here, so any other one does not reach this intent. */
    private fun MockKMatcherScope.viewStatusPage(): Intent =
        constructedWith(
            EqMatcher(Intent.ACTION_VIEW),
            OfTypeMatcher<Uri>(Uri::class),
        )

    @Test
    fun `show posts 1007 on the status channel with the affected services`() {
        permission(granted = true)

        alerts.show(ArcTunnelServiceProblem("degraded", listOf("Tunnels", "Database")), sdkInt = 33)

        verify { statusChannelBuilder().setContentTitle("Title") }
        verify { statusChannelBuilder().setContentText("Affected") }
        verify { anyConstructed<NotificationCompat.BigTextStyle>().bigText("Affected") }
        verify { statusChannelBuilder().setStyle(ofType<NotificationCompat.BigTextStyle>()) }
        verify { statusChannelBuilder().setSmallIcon(R.drawable.ic_notification) }
        verify { statusChannelBuilder().setCategory(NotificationCompat.CATEGORY_STATUS) }
        val body = R.string.server_arc_tunnel_status_body_affected
        verify { resources.getString(body, "degradato", "Tunnels, Database") }
        verify { manager.notify(NOTIFICATION_ID, notification) }
    }

    @Test
    fun `show with no affected services uses the generic text`() {
        permission(granted = true)

        alerts.show(ArcTunnelServiceProblem("degraded", emptyList()), sdkInt = 33)

        verify { statusChannelBuilder().setContentText("Generic") }
        verify { resources.getString(R.string.server_arc_tunnel_status_body, "degradato") }
        verify { manager.notify(NOTIFICATION_ID, notification) }
    }

    @Test
    fun `show alerts once and a tap opens the status page`() {
        permission(granted = true)

        alerts.show(ArcTunnelServiceProblem("degraded", emptyList()), sdkInt = 33)

        verify { statusChannelBuilder().setOnlyAlertOnce(true) }
        verify { statusChannelBuilder().setAutoCancel(true) }
        verify { statusChannelBuilder().setContentIntent(tap) }
    }

    @Test
    fun `show without POST_NOTIFICATIONS posts nothing`() {
        permission(granted = false)

        alerts.show(ArcTunnelServiceProblem("degraded", emptyList()), sdkInt = 33)

        verify(exactly = 0) { manager.notify(any<Int>(), any()) }
    }

    @Test
    fun `canShow with the permission and the channel on`() {
        permission(granted = true)

        assertTrue(alerts.canShow())
    }

    @Test
    fun `canShow is false without POST_NOTIFICATIONS`() {
        permission(granted = false)

        assertFalse(alerts.canShow())
    }

    @Test
    fun `canShow is false with the channel turned off`() {
        permission(granted = true)
        every { channel.importance } returns NotificationManager.IMPORTANCE_NONE

        assertFalse(alerts.canShow())
    }

    @Test
    fun `canShow does not block on a channel the system does not have`() {
        permission(granted = true)
        every { manager.getNotificationChannel(McpApplication.ARC_TUNNEL_STATUS_CHANNEL_ID) } returns null

        assertTrue(alerts.canShow())
    }

    @Test
    fun `clear cancels 1007`() {
        alerts.clear()

        verify { manager.cancel(NOTIFICATION_ID) }
    }

    @Test
    fun `clearLeftover cancels 1007`() {
        ArcTunnelServiceAlertsImpl.clearLeftover(context)

        verify { manager.cancel(NOTIFICATION_ID) }
    }

    private companion object {
        const val NOTIFICATION_ID = 1007
        const val IMMUTABLE_UPDATE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
