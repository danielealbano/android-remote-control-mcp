package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SmsPermissions")
class SmsPermissionsTest {
    private val packageManager: PackageManager = mockk()
    private val context: Context = mockk(relaxed = true)

    @BeforeEach
    fun setUp() {
        every { context.packageManager } returns packageManager
        mockkStatic(ContextCompat::class)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    @Test
    fun `messaging feature on Android 13 and later`() {
        every { packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING) } returns true
        assertTrue(SmsPermissions.isMessagingSupported(context, sdkInt = 33))
        every { packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING) } returns false
        assertFalse(SmsPermissions.isMessagingSupported(context, sdkInt = 33))
    }

    @Test
    fun `messaging on Android 12 asks TelephonyManager because the feature is API 33`() {
        val telephony = mockk<TelephonyManager>()
        every { context.getSystemService(Context.TELEPHONY_SERVICE) } returns telephony
        every { telephony.isSmsCapable } returns true
        assertTrue(SmsPermissions.isMessagingSupported(context, sdkInt = 31))
        every { telephony.isSmsCapable } returns false
        assertFalse(SmsPermissions.isMessagingSupported(context, sdkInt = 31))
    }

    @Test
    fun `sms needs all three permissions`() {
        SmsPermissions.SMS_PERMISSIONS.forEach { permission ->
            SmsPermissions.SMS_PERMISSIONS.forEach { granted ->
                every { ContextCompat.checkSelfPermission(context, granted) } returns
                    if (granted == permission) PackageManager.PERMISSION_DENIED else PackageManager.PERMISSION_GRANTED
            }
            assertFalse(SmsPermissions.isGranted(context), permission)
        }
        SmsPermissions.SMS_PERMISSIONS.forEach { granted ->
            every { ContextCompat.checkSelfPermission(context, granted) } returns PackageManager.PERMISSION_GRANTED
        }
        assertTrue(SmsPermissions.isGranted(context))
    }
}
