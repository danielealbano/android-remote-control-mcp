package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** The checks behind the Calendar tools, next to [PermissionUtils]. */
object CalendarPermissions {
    /** The two permissions of the Calendar optional permission, requested together. */
    val CALENDAR_PERMISSIONS: List<String> =
        listOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )

    /**
     * Checks whether both of [CALENDAR_PERMISSIONS] are granted.
     *
     * @param context Application context.
     * @return `true` if the two calendar permissions are granted, `false` otherwise.
     */
    fun isCalendarPermissionGranted(context: Context): Boolean =
        CALENDAR_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
}
