package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("NotificationPermissions")
class NotificationPermissionsTest {
    private val context = mockk<Context>()

    @BeforeEach
    fun setUp() {
        mockkStatic(ContextCompat::class)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    @Test
    fun `the permission is required from Android 13`() {
        assertFalse(NotificationPermissions.isPermissionRequired(31))
        assertFalse(NotificationPermissions.isPermissionRequired(32))
        assertTrue(NotificationPermissions.isPermissionRequired(33))
        assertTrue(NotificationPermissions.isPermissionRequired(34))
    }

    @Test
    fun `notifications are allowed on Android 12 without checking the permission`() {
        for (sdkInt in listOf(31, 32)) {
            assertTrue(NotificationPermissions.granted(context, sdkInt))
        }
        verify(exactly = 0) { ContextCompat.checkSelfPermission(any(), any()) }
    }

    @Test
    fun `on Android 13 the granted check decides`() {
        every {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } returns PackageManager.PERMISSION_GRANTED
        assertTrue(NotificationPermissions.granted(context, 33))

        every {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } returns PackageManager.PERMISSION_DENIED
        assertFalse(NotificationPermissions.granted(context, 33))
    }
}
