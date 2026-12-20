package com.danielealbano.androidremotecontrolmcp.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** Separate grants: subscribing to broadcasts does not require access to the inbox or permission to send. */
data class SmsPermissions(
    val read: Boolean = false,
    val send: Boolean = false,
    val receive: Boolean = false,
) {
    companion object {
        fun status(context: Context): SmsPermissions {
            fun granted(permission: String): Boolean =
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

            return SmsPermissions(
                read = granted(Manifest.permission.READ_SMS),
                send = granted(Manifest.permission.SEND_SMS),
                receive = granted(Manifest.permission.RECEIVE_SMS),
            )
        }
    }
}
