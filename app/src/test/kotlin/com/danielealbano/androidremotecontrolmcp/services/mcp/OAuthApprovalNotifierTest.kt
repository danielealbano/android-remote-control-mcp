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
import com.danielealbano.androidremotecontrolmcp.utils.NotificationPermissions
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** The pending-approvals notification, its text in Italian, the language the tests use. */
@DisplayName("OAuthApprovalNotifier")
class OAuthApprovalNotifierTest {
    private val resources = mockk<Resources>()
    private val manager = mockk<NotificationManagerCompat>(relaxed = true)
    private val notification = mockk<Notification>()
    private val context =
        mockk<Context>(relaxed = true) { every { resources } returns this@OAuthApprovalNotifierTest.resources }

    @BeforeEach
    fun setUp() {
        mockkStatic(NotificationManagerCompat::class, PendingIntent::class, ContextCompat::class)
        mockkObject(PermissionUtils, NotificationPermissions)
        mockkConstructor(NotificationCompat.Builder::class)
        every { NotificationManagerCompat.from(any()) } returns manager
        every { PendingIntent.getActivity(any(), any(), any(), any()) } returns mockk(relaxed = true)
        every { anyConstructed<NotificationCompat.Builder>().build() } returns notification
        every { context.getString(R.string.notification_oauth_approval_title) } returns "Richiesta in attesa"
        every { resources.getQuantityString(R.plurals.notification_oauth_approval_body, 3, 3) } returns
            "3 richieste in attesa: tocca per esaminarle"
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun permission(granted: Boolean) {
        every { ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) } returns
            if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }

    @Test
    fun `the text says how many requests wait, with the count as both the plural form and the number`() {
        permission(granted = true)

        OAuthApprovalNotifier.post(context, 3, sdkInt = 33)

        val text = "3 richieste in attesa: tocca per esaminarle"
        verify { anyConstructed<NotificationCompat.Builder>().setContentText(text) }
        verify { manager.notify(OAuthApprovalNotifier.NOTIFICATION_ID, notification) }
    }

    @Test
    fun `nothing is posted without the notifications permission`() {
        permission(granted = false)

        OAuthApprovalNotifier.post(context, 3, sdkInt = 33)

        verify(exactly = 0) { manager.notify(any(), any()) }
    }
}
