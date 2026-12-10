@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.uiText

private const val PROGRESS_SIZE_DP = 16

/**
 * The dialog of a "Register with" [flow]: the question with its yes ([onConfirm]) and Cancel, the wait for the URL
 * with Cancel, or the failure with Close; all of them end with [onClose]. The wait stays up until the URL is there:
 * a tap outside does not close it, Back cancels it. Nothing for no flow or a [RegisterFlowState.Ready] one.
 */
@Composable
fun RegisterFlowDialog(
    flow: RegisterFlowState?,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    when (flow) {
        null, is RegisterFlowState.Ready -> Unit
        is RegisterFlowState.Asking -> AskingDialog(flow, onConfirm, onClose)
        is RegisterFlowState.Waiting -> WaitingDialog(flow.target, onClose)
        is RegisterFlowState.Failed -> FailedDialog(flow, onClose)
    }
}

@Composable
private fun AskingDialog(
    asking: RegisterFlowState.Asking,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { DialogTitle(asking.target) },
        text = { Text(stringResource(RegisterFlow.questionRes(asking))) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(RegisterFlow.confirmRes(asking)))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.register_action_cancel))
            }
        },
    )
}

@Composable
private fun WaitingDialog(
    target: RegisterTarget,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { DialogTitle(target) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(PROGRESS_SIZE_DP.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.register_waiting_url))
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.register_action_cancel))
            }
        },
    )
}

@Composable
private fun FailedDialog(
    failed: RegisterFlowState.Failed,
    onClose: () -> Unit,
) {
    val message =
        when (val failure = failed.failure) {
            RegisterFailure.AccessibilityOff -> stringResource(R.string.register_failed_accessibility)
            RegisterFailure.TunnelFailed -> stringResource(R.string.register_failed_tunnel)
            is RegisterFailure.ServerFailed -> uiText(R.string.register_failed_server, failure.text).resolve()
        }
    AlertDialog(
        onDismissRequest = onClose,
        title = { DialogTitle(failed.target) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.register_action_close))
            }
        },
    )
}

/** "Register with <service>". */
@Composable
private fun DialogTitle(target: RegisterTarget) {
    Text(stringResource(R.string.register_button_description, stringResource(target.labelRes)))
}
