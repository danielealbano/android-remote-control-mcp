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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CallsPermissions")
class CallsPermissionsTest {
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

    private fun grant(denied: String?) {
        CallsPermissions.CALLS_PERMISSIONS.forEach { permission ->
            every { ContextCompat.checkSelfPermission(context, permission) } returns
                if (permission == denied) PackageManager.PERMISSION_DENIED else PackageManager.PERMISSION_GRANTED
        }
    }

    @Test
    fun `calls needs all five permissions`() {
        assertEquals(
            listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.ANSWER_PHONE_CALLS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_PHONE_NUMBERS,
            ),
            CallsPermissions.CALLS_PERMISSIONS,
        )
        CallsPermissions.CALLS_PERMISSIONS.forEach { missing ->
            grant(denied = missing)
            assertFalse(CallsPermissions.isCallsPermissionGranted(context), missing)
        }
        grant(denied = null)
        assertTrue(CallsPermissions.isCallsPermissionGranted(context))
    }

    @Test
    fun `calling feature on Android 13 and later`() {
        every { packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING) } returns true
        assertTrue(CallsPermissions.isCallingSupported(context, sdkInt = 33))
        every { packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING) } returns false
        assertFalse(CallsPermissions.isCallingSupported(context, sdkInt = 33))
    }

    @Test
    fun `calling on Android 12 asks TelephonyManager because the feature is API 33`() {
        val telephony = mockk<TelephonyManager>()
        every { context.getSystemService(Context.TELEPHONY_SERVICE) } returns telephony
        every { telephony.isVoiceCapable } returns true
        assertTrue(CallsPermissions.isCallingSupported(context, sdkInt = 31))
        every { telephony.isVoiceCapable } returns false
        assertFalse(CallsPermissions.isCallingSupported(context, sdkInt = 31))
    }
}
