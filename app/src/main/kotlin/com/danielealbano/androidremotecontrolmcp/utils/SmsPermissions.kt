package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/** Android presents the SMS group in one dialog. Require the complete group even after a partial grant. */
object SmsPermissions {
    val SMS_PERMISSIONS =
        listOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
        )

    fun isGranted(context: Context): Boolean =
        SMS_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Whether the device can send SMS: `FEATURE_TELEPHONY_MESSAGING` on Android 13 and later, where the
     * feature exists, and `TelephonyManager.isSmsCapable()` below it, since the feature was added in
     * API 33 and `hasSystemFeature` reports it absent on Android 12.
     */
    @Suppress("DEPRECATION")
    fun isMessagingSupported(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean =
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)
        } else {
            (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)?.isSmsCapable == true
        }
}
