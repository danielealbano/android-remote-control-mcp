package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.TelephonyManager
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
     * Checks whether the device can place calls: `FEATURE_TELEPHONY_CALLING` on Android 13 and later,
     * where the feature exists, and `TelephonyManager.isVoiceCapable()` below it, since the feature
     * was added in API 33 and `hasSystemFeature` reports it absent on Android 12.
     *
     * @param context Application context.
     * @param sdkInt The API level to check for; tests pass it so both branches run on the JVM.
     * @return `true` on a device with calling, `false` otherwise.
     */
    @Suppress("DEPRECATION")
    fun isCallingSupported(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean =
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING)
        } else {
            (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)?.isVoiceCapable == true
        }
}
