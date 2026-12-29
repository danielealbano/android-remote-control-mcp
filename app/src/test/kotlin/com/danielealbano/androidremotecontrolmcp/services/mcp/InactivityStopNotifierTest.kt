package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.R
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** The notification of a server that stopped by itself, its text in Italian, the language the tests use. */
@DisplayName("InactivityStopNotifier")
class InactivityStopNotifierTest {
    private val resources = mockk<Resources>()
    private val manager = mockk<NotificationManagerCompat>(relaxed = true)
    private val notification = mockk<Notification>()
    private val context =
        mockk<Context>(relaxed = true) { every { resources } returns this@InactivityStopNotifierTest.resources }

    @BeforeEach
    fun setUp() {
        mockkStatic(ContextCompat::class, NotificationManagerCompat::class, PendingIntent::class)
        mockkConstructor(NotificationCompat.Builder::class)
        every { NotificationManagerCompat.from(any()) } returns manager
        every { PendingIntent.getActivity(any(), any(), any(), any()) } returns mockk(relaxed = true)
        every { anyConstructed<NotificationCompat.Builder>().build() } returns notification
        every { resources.getQuantityString(R.plurals.auto_stop_hours, 2, 2) } returns "2 ore"
        every { context.getString(R.string.notification_auto_stop_title) } returns "Server MCP arrestato"
        every { context.getString(R.string.notification_auto_stop_body, "2 ore") } returns BODY
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun permission(granted: Boolean) {
        val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        every { ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) } returns result
    }

    @Test
    fun `the text names the time the user set`() {
        permission(granted = true)

        InactivityStopNotifier.post(context, 120, sdkInt = 33)

        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle("Server MCP arrestato") }
        verify { anyConstructed<NotificationCompat.Builder>().setContentText(BODY) }
        verify { manager.notify(InactivityStopNotifier.NOTIFICATION_ID, notification) }
    }

    @Test
    fun `nothing is posted without the notifications permission`() {
        permission(granted = false)

        InactivityStopNotifier.post(context, 120, sdkInt = 33)

        verify(exactly = 0) { manager.notify(any(), any()) }
    }

    @Test
    fun `cancel removes it`() {
        InactivityStopNotifier.cancel(context)

        verify { manager.cancel(InactivityStopNotifier.NOTIFICATION_ID) }
    }

    private companion object {
        const val BODY = "Non è stato usato per il tempo impostato (2 ore). Tocca per aprire l'app."
    }
}
