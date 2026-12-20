package com.danielealbano.androidremotecontrolmcp.utils

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.provider.Settings
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions.Status
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AppListPermissionsTest {
    private val packageManager = mockk<PackageManager>()
    private val contentResolver = mockk<ContentResolver>()
    private val context =
        mockk<Context> {
            every { packageManager } returns this@AppListPermissionsTest.packageManager
            every { contentResolver } returns this@AppListPermissionsTest.contentResolver
        }

    @BeforeEach
    fun setUp() {
        mockkStatic(Settings.Secure::class)
        every { Settings.Secure.getInt(contentResolver, AppListPermissions.OEM_SWITCH, 0) } returns 0
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Settings.Secure::class)
    }

    /** Makes the package manager define [name] with [protection], or not define it when [protection] is null. */
    private fun definePermission(
        name: String,
        protection: Int?,
    ) {
        if (protection == null) {
            every { packageManager.getPermissionInfo(name, 0) } throws PackageManager.NameNotFoundException()
        } else {
            every { packageManager.getPermissionInfo(name, 0) } returns
                mockk<PermissionInfo> { every { this@mockk.protection } returns protection }
        }
    }

    @Test
    fun `requiredPermission finds the standard permission when the phone defines it as dangerous`() {
        definePermission(AppListPermissions.STANDARD, PermissionInfo.PROTECTION_DANGEROUS)

        assertEquals(AppListPermissions.STANDARD, AppListPermissions.requiredPermission(context))
    }

    @Test
    fun `requiredPermission falls back to Samsung's permission and ignores one that is not dangerous`() {
        definePermission(AppListPermissions.STANDARD, PermissionInfo.PROTECTION_NORMAL)
        definePermission(AppListPermissions.SAMSUNG, PermissionInfo.PROTECTION_DANGEROUS)

        assertEquals(AppListPermissions.SAMSUNG, AppListPermissions.requiredPermission(context))
    }

    @Test
    fun `requiredPermission finds none on a phone that defines neither permission`() {
        definePermission(AppListPermissions.STANDARD, null)
        definePermission(AppListPermissions.SAMSUNG, null)

        assertNull(AppListPermissions.requiredPermission(context))
    }

    @Test
    fun `requiredPermission takes the standard permission when only the OEM setting is on`() {
        definePermission(AppListPermissions.STANDARD, null)
        every { Settings.Secure.getInt(contentResolver, AppListPermissions.OEM_SWITCH, 0) } returns 1

        assertEquals(AppListPermissions.STANDARD, AppListPermissions.requiredPermission(context))
    }

    @Test
    fun `standard runtime permission wins over Samsung and does not need the OEM flag`() {
        val queried = mutableListOf<String>()
        val result =
            AppListPermissions.selectPermission(
                isDangerous = {
                    queried.add(it)
                    true
                },
                standardEnabled = { error("Should not read the OEM flag") },
            )
        assertEquals(AppListPermissions.STANDARD, result)
        assertEquals(listOf(AppListPermissions.STANDARD), queried)
    }

    @Test
    fun `OEM flag selects standard even without a declared dangerous permission`() {
        assertEquals(AppListPermissions.STANDARD, AppListPermissions.selectPermission({ false }, { true }))
    }

    @Test
    fun `Samsung is a fallback and unsupported devices need no grant`() {
        val result = AppListPermissions.selectPermission({ it == AppListPermissions.SAMSUNG }, { false })
        assertEquals(AppListPermissions.SAMSUNG, result)
        assertNull(AppListPermissions.selectPermission({ false }, { false }))
    }

    @Test
    fun `only a supported device without a grant blocks listing`() {
        val permission = AppListPermissions.STANDARD
        val notRequired = AppListPermissions.statusFor(null) { error("Should not check an unknown permission") }
        val denied = AppListPermissions.statusFor(permission) { false }
        val granted = AppListPermissions.statusFor(permission) { it == permission }
        assertEquals(Status.NOT_REQUIRED, notRequired)
        assertTrue(notRequired.allowsListing)
        assertEquals(Status.NOT_GRANTED, denied)
        assertFalse(denied.allowsListing)
        assertEquals(Status.GRANTED, granted)
        assertTrue(granted.allowsListing)
    }
}
