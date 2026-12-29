package com.danielealbano.androidremotecontrolmcp.utils

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@Suppress("DEPRECATION")
@DisplayName("PackageManagerCompat")
class PackageManagerCompatTest {
    private val packageManager = mockk<PackageManager>()
    private val intent = mockk<Intent>()

    @AfterEach
    fun tearDown() {
        unmockkStatic(PackageManager.ResolveInfoFlags::class, PackageManager.PackageInfoFlags::class)
        unmockkStatic(PackageManager.ApplicationInfoFlags::class)
    }

    @Test
    fun `queryIntentActivitiesCompat uses ResolveInfoFlags on API 33`() {
        val flags = mockk<PackageManager.ResolveInfoFlags>()
        val expected = listOf<ResolveInfo>()
        mockkStatic(PackageManager.ResolveInfoFlags::class)
        every { PackageManager.ResolveInfoFlags.of(64L) } returns flags
        every { packageManager.queryIntentActivities(intent, flags) } returns expected

        assertEquals(expected, packageManager.queryIntentActivitiesCompat(intent, 64, sdkInt = 33))

        verify { PackageManager.ResolveInfoFlags.of(64L) }
        verify { packageManager.queryIntentActivities(intent, flags) }
    }

    @Test
    fun `queryIntentActivitiesCompat uses int flags below API 33`() {
        val expected = listOf<ResolveInfo>()
        every { packageManager.queryIntentActivities(intent, 64) } returns expected

        assertEquals(expected, packageManager.queryIntentActivitiesCompat(intent, 64, sdkInt = 32))

        verify { packageManager.queryIntentActivities(intent, 64) }
    }

    @Test
    fun `resolveActivityCompat uses ResolveInfoFlags on API 33`() {
        val flags = mockk<PackageManager.ResolveInfoFlags>()
        val expected = mockk<ResolveInfo>()
        mockkStatic(PackageManager.ResolveInfoFlags::class)
        every { PackageManager.ResolveInfoFlags.of(128L) } returns flags
        every { packageManager.resolveActivity(intent, flags) } returns expected

        assertEquals(expected, packageManager.resolveActivityCompat(intent, 128, sdkInt = 33))

        verify { PackageManager.ResolveInfoFlags.of(128L) }
        verify { packageManager.resolveActivity(intent, flags) }
    }

    @Test
    fun `resolveActivityCompat uses int flags below API 33`() {
        val expected = mockk<ResolveInfo>()
        every { packageManager.resolveActivity(intent, 128) } returns expected

        assertEquals(expected, packageManager.resolveActivityCompat(intent, 128, sdkInt = 31))

        verify { packageManager.resolveActivity(intent, 128) }
    }

    @Test
    fun `resolveActivityCompat passes null through`() {
        every { packageManager.resolveActivity(intent, 0) } returns null

        assertNull(packageManager.resolveActivityCompat(intent, 0, sdkInt = 31))
    }

    @Test
    fun `getPackageInfoCompat selects the overload of its API level`() {
        val info = mockk<android.content.pm.PackageInfo>(relaxed = true)
        val flags = mockk<PackageManager.PackageInfoFlags>()
        mockkStatic(PackageManager.PackageInfoFlags::class)
        every { PackageManager.PackageInfoFlags.of(256L) } returns flags
        every { packageManager.getPackageInfo("pkg", flags) } returns info
        every { packageManager.getPackageInfo("pkg", 256) } returns info

        assertEquals(info, packageManager.getPackageInfoCompat("pkg", 256, sdkInt = 33))
        assertEquals(info, packageManager.getPackageInfoCompat("pkg", 256, sdkInt = 31))

        verify { packageManager.getPackageInfo("pkg", flags) }
        verify { packageManager.getPackageInfo("pkg", 256) }
    }

    @Test
    fun `getApplicationInfoCompat selects the overload of its API level`() {
        val info = mockk<android.content.pm.ApplicationInfo>(relaxed = true)
        val flags = mockk<PackageManager.ApplicationInfoFlags>()
        mockkStatic(PackageManager.ApplicationInfoFlags::class)
        every { PackageManager.ApplicationInfoFlags.of(512L) } returns flags
        every { packageManager.getApplicationInfo("pkg", flags) } returns info
        every { packageManager.getApplicationInfo("pkg", 512) } returns info

        assertEquals(info, packageManager.getApplicationInfoCompat("pkg", 512, sdkInt = 33))
        assertEquals(info, packageManager.getApplicationInfoCompat("pkg", 512, sdkInt = 32))

        verify { packageManager.getApplicationInfo("pkg", flags) }
        verify { packageManager.getApplicationInfo("pkg", 512) }
    }

    @Test
    fun `getPackageUidCompat selects the overload of its API level`() {
        val flags = mockk<PackageManager.PackageInfoFlags>()
        mockkStatic(PackageManager.PackageInfoFlags::class)
        every { PackageManager.PackageInfoFlags.of(0L) } returns flags
        every { packageManager.getPackageUid("pkg", flags) } returns 10001
        every { packageManager.getPackageUid("pkg", 0) } returns 10001

        assertEquals(10001, packageManager.getPackageUidCompat("pkg", 0, sdkInt = 33))
        assertEquals(10001, packageManager.getPackageUidCompat("pkg", 0, sdkInt = 31))

        verify { packageManager.getPackageUid("pkg", flags) }
        verify { packageManager.getPackageUid("pkg", 0) }
    }
}
