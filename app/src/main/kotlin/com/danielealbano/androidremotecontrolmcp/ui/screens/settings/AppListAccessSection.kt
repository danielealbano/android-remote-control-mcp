@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.services.apps.AppListVisibility
import com.danielealbano.androidremotecontrolmcp.services.apps.summarizeAppListVisibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AppListAccessSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var visibility by remember { mutableStateOf<AppListVisibility?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var checkFailed by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = stringResource(R.string.permission_app_list), style = MaterialTheme.typography.bodyLarge)
        Text(
            text = stringResource(R.string.permission_app_list_rationale),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val status = appListStatus(visibility, isChecking, checkFailed)
        if (status != null) {
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        OutlinedButton(
            enabled = !isChecking,
            onClick = {
                isChecking = true
                scope.launch {
                    visibility = withContext(Dispatchers.IO) { readAppListVisibility(context) }
                    checkFailed = visibility == null
                    isChecking = false
                }
            },
        ) {
            Text(text = stringResource(R.string.permission_app_list_check))
        }

        AppListSettingsButton()
    }
}

@Composable
private fun appListStatus(
    visibility: AppListVisibility?,
    isChecking: Boolean,
    checkFailed: Boolean,
): String? =
    when {
        isChecking -> stringResource(R.string.permission_app_list_checking)
        checkFailed -> stringResource(R.string.permission_app_list_check_failed)
        visibility == null -> null
        visibility.possiblyLimited -> stringResource(R.string.permission_app_list_limited, visibility.visibleCount)
        else -> stringResource(R.string.permission_app_list_visible, visibility.visibleCount)
    }

private fun readAppListVisibility(context: Context): AppListVisibility? =
    try {
        val flags = PackageManager.ApplicationInfoFlags.of(0)
        val apps = context.packageManager.getInstalledApplications(flags)
        summarizeAppListVisibility(context.packageName, apps.map { it.packageName })
    } catch (_: SecurityException) {
        null
    }

@Composable
private fun AppListSettingsButton() {
    val context = LocalContext.current
    var settingsFailed by remember { mutableStateOf(false) }

    OutlinedButton(
        onClick = {
            val intent =
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
            try {
                context.startActivity(intent)
                settingsFailed = false
            } catch (_: ActivityNotFoundException) {
                settingsFailed = true
            }
        },
    ) {
        Text(text = stringResource(R.string.permission_app_list_open_settings))
    }

    if (settingsFailed) {
        Text(
            text = stringResource(R.string.permission_app_list_settings_failed),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
