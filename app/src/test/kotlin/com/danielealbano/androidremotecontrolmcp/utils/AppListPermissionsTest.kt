package com.danielealbano.androidremotecontrolmcp.utils

import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions.Status
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppListPermissionsTest {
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
