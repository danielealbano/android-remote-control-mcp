@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.ChannelViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsMonitorScreen(
    viewModel: ChannelViewModel,
    onNavigateBack: () -> Unit,
) {
    val config by viewModel.eventChannelConfig.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { TopBarTitle(stringResource(R.string.calls_monitor_title)) },
                navigationIcon = { TopBarBackButton(onClick = onNavigateBack) },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding)) {
            item {
                CallsToggleRow(
                    title = R.string.calls_monitor_notify_ringing,
                    description = R.string.calls_monitor_notify_ringing_description,
                    checked = config.calls.notifyOnRinging,
                    onCheckedChange = viewModel::updateCallsNotifyOnRinging,
                )
            }
            item {
                CallsToggleRow(
                    title = R.string.calls_monitor_notify_started,
                    description = R.string.calls_monitor_notify_started_description,
                    checked = config.calls.notifyOnStarted,
                    onCheckedChange = viewModel::updateCallsNotifyOnStarted,
                )
            }
            item {
                CallsToggleRow(
                    title = R.string.calls_monitor_notify_ended,
                    description = R.string.calls_monitor_notify_ended_description,
                    checked = config.calls.notifyOnEnded,
                    onCheckedChange = viewModel::updateCallsNotifyOnEnded,
                )
            }
            item {
                CallsToggleRow(
                    title = R.string.calls_monitor_notify_missed,
                    description = R.string.calls_monitor_notify_missed_description,
                    checked = config.calls.notifyOnMissed,
                    onCheckedChange = viewModel::updateCallsNotifyOnMissed,
                )
            }
        }
    }
}

/** One call event toggle, drawn like the Wi-Fi Monitor toggles: the whole row switches it. */
@Composable
private fun CallsToggleRow(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        modifier =
            Modifier.toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(description)) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.minimumInteractiveComponentSize(),
            )
        },
    )
}
