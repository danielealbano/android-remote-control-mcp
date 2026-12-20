package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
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

@DisplayName("CalendarPermissions")
class CalendarPermissionsTest {
    private val context: Context = mockk(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkStatic(ContextCompat::class)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    private fun grant(denied: String?) {
        CalendarPermissions.CALENDAR_PERMISSIONS.forEach { permission ->
            every { ContextCompat.checkSelfPermission(context, permission) } returns
                if (permission == denied) PackageManager.PERMISSION_DENIED else PackageManager.PERMISSION_GRANTED
        }
    }

    @Test
    fun `calendar needs both permissions`() {
        assertEquals(
            listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            CalendarPermissions.CALENDAR_PERMISSIONS,
        )
        CalendarPermissions.CALENDAR_PERMISSIONS.forEach { missing ->
            grant(denied = missing)
            assertFalse(CalendarPermissions.isCalendarPermissionGranted(context), missing)
        }
        grant(denied = null)
        assertTrue(CalendarPermissions.isCalendarPermissionGranted(context))
    }
}
