package com.danielealbano.androidremotecontrolmcp.utils

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Detects the optional app-list runtime permission used by some Android builds. */
object AppListPermissions {
    internal const val STANDARD = "com.android.permission.GET_INSTALLED_APPS"
    internal const val SAMSUNG = "com.samsung.android.permission.GET_APP_LIST"
    internal const val OEM_SWITCH = "oem_installed_apps_runtime_permission_enable"

    enum class Status {
        NOT_REQUIRED,
        NOT_GRANTED,
        GRANTED,
        ;

        val allowsListing: Boolean get() = this != NOT_GRANTED
    }

    fun requiredPermission(context: Context): String? =
        selectPermission(
            isDangerous = { name -> isDangerous(context.packageManager, name) },
            standardEnabled = { Settings.Secure.getInt(context.contentResolver, OEM_SWITCH, 0) == 1 },
        )

    fun status(context: Context): Status =
        statusFor(requiredPermission(context)) {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    internal fun selectPermission(
        isDangerous: (String) -> Boolean,
        standardEnabled: () -> Boolean,
    ): String? =
        when {
            isDangerous(STANDARD) || standardEnabled() -> STANDARD
            isDangerous(SAMSUNG) -> SAMSUNG
            else -> null
        }

    internal fun statusFor(
        permission: String?,
        isGranted: (String) -> Boolean,
    ): Status =
        when {
            permission == null -> Status.NOT_REQUIRED
            isGranted(permission) -> Status.GRANTED
            else -> Status.NOT_GRANTED
        }

    @Suppress("DEPRECATION") // This overload works on all supported Android versions.
    private fun isDangerous(
        packageManager: PackageManager,
        name: String,
    ): Boolean =
        try {
            val info = packageManager.getPermissionInfo(name, 0)
            (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
}
