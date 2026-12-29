package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Notification permission checks that depend on the Android version: `POST_NOTIFICATIONS` exists from
 * API 33 (Android 13), and below it notifications need no runtime permission, so both the requirement
 * and the granted check differ on Android 12 and below.
 *
 * The `sdkInt` parameter defaults to [Build.VERSION.SDK_INT] and exists so JVM tests can run both
 * branches (`Build.VERSION.SDK_INT` is 0 on the JVM).
 */
internal object NotificationPermissions {
    /** Whether the `POST_NOTIFICATIONS` runtime permission is required on [sdkInt] (Android 13 and later). */
    fun isPermissionRequired(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU

    /**
     * Whether notifications may be posted on [sdkInt]: always below API 33, where the runtime
     * permission does not exist, and otherwise when `POST_NOTIFICATIONS` is granted.
     */
    fun granted(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean =
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
}
