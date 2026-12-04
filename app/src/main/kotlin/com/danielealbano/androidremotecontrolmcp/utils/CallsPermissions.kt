package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** The checks behind the Calls tools and the call events, next to [PermissionUtils]. */
object CallsPermissions {
    /** The five permissions of the Calls optional permission, requested together. */
    val CALLS_PERMISSIONS: List<String> =
        listOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_NUMBERS,
        )

    /**
     * Checks whether all of [CALLS_PERMISSIONS] are granted.
     *
     * @param context Application context.
     * @return `true` if the five calls permissions are granted, `false` otherwise.
     */
    fun isCallsPermissionGranted(context: Context): Boolean =
        CALLS_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Checks whether the device can place calls (`FEATURE_TELEPHONY_CALLING`).
     *
     * @param context Application context.
     * @return `true` on a device with calling, `false` otherwise.
     */
    fun isCallingSupported(context: Context): Boolean {
        val packageManager = context.packageManager
        return packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING)
    }
}
