package com.danielealbano.androidremotecontrolmcp.services.storage

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.data.model.runtimeReadMediaPermission
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class PermissionCheckerImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : PermissionChecker {
        override fun hasPermission(permission: String): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                runtimeReadMediaPermission(permission, Build.VERSION.SDK_INT) ?: permission,
            ) == PackageManager.PERMISSION_GRANTED
    }
