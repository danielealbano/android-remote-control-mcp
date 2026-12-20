@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.Manifest
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.SmsPermissions

@Composable
internal fun SmsPermissionRows(
    sms: SmsPermissions,
    request: (String) -> Unit,
) {
    SmsPermissionRow(sms.read, R.string.permission_sms_read, R.string.permission_sms_read_rationale) {
        request(Manifest.permission.READ_SMS)
    }
    SmsPermissionRow(sms.send, R.string.permission_sms_send, R.string.permission_sms_send_rationale) {
        request(Manifest.permission.SEND_SMS)
    }
    SmsPermissionRow(sms.receive, R.string.permission_sms_receive, R.string.permission_sms_receive_rationale) {
        request(Manifest.permission.RECEIVE_SMS)
    }
}

@Composable
private fun SmsPermissionRow(
    granted: Boolean,
    label: Int,
    rationale: Int,
    request: () -> Unit,
) {
    PermissionRow(
        label = stringResource(label),
        rationale = stringResource(rationale),
        isEnabled = granted,
        buttonText = stringResource(if (granted) R.string.permission_granted else R.string.permission_grant),
        onAction = request,
        actionEnabled = !granted,
    )
    Spacer(modifier = Modifier.height(8.dp))
}
