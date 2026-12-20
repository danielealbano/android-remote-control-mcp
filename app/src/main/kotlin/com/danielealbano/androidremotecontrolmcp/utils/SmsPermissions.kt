package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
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

    fun isMessagingSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)
}
