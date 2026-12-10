package com.danielealbano.androidremotecontrolmcp.services.apps

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.LocaleList
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("AppIconCache")
class AppIconCacheTest {
    private lateinit var pm: PackageManager
    private lateinit var appLocales: LocaleList
    private lateinit var cache: AppIconCache

    @BeforeEach
    fun setUp() {
        pm = mockk()
        appLocales = mockk { every { get(0) } returns Locale.ITALY }
        val context =
            mockk<Context> {
                every { packageManager } returns pm
                every { resources.configuration.locales } returns appLocales
            }
        cache = AppIconCache(context)
    }

    @Test
    fun `getLaunchableApps maps resolve infos to package and label sorted case-insensitively`() {
        // "Beta" < "alpha" in a case-sensitive sort and the package order is reversed, so this order only holds for a
        // case-insensitive sort by label.
        stubLaunchableApps(resolveInfo("com.a", "Beta"), resolveInfo("com.b", "alpha"))

        val apps = cache.getLaunchableApps()

        assertEquals(listOf("com.b" to "alpha", "com.a" to "Beta"), apps)
    }

    @Test
    fun `getLaunchableApps sorts labels in the order of the user's language, accented letters with their letter`() {
        // By code point É comes after Z
        stubLaunchableApps(resolveInfo("com.z", "Zeta"), resolveInfo("com.e", "Élan"), resolveInfo("com.a", "Alpha"))

        val apps = cache.getLaunchableApps()

        assertEquals(listOf("com.a" to "Alpha", "com.e" to "Élan", "com.z" to "Zeta"), apps)
        // The order is the one of the app's language, not of the device's default locale
        verify { appLocales[0] }
    }

    @Test
    fun `getLaunchableApps skips blank labels and labels equal to the package name`() {
        stubLaunchableApps(resolveInfo("com.x", "  "), resolveInfo("com.y", "com.y"), resolveInfo("com.z", "Zed"))

        val apps = cache.getLaunchableApps()

        assertEquals(listOf("com.z" to "Zed"), apps)
    }

    @Test
    fun `getLaunchableApps returns the cached list on the second call`() {
        stubLaunchableApps(resolveInfo("com.a", "Alpha"))

        val first = cache.getLaunchableApps()
        val second = cache.getLaunchableApps()

        assertEquals(first, second)
        verify(exactly = 1) { pm.queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>()) }
    }

    /** `ResolveInfoFlags.of(0)` returns null in JVM unit tests, so the flags matcher must accept null. */
    private fun stubLaunchableApps(vararg infos: ResolveInfo) {
        every { pm.queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>()) } returns infos.toList()
    }

    private fun resolveInfo(
        pkg: String,
        label: String,
    ): ResolveInfo {
        val info = spyk(ResolveInfo())
        info.activityInfo = ActivityInfo().apply { packageName = pkg }
        every { info.loadLabel(pm) } returns label
        return info
    }
}
