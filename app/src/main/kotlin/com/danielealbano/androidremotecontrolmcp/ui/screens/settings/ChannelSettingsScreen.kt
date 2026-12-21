@file:Suppress("FunctionNaming", "LongMethod")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.ClipData
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.ChannelViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelSettingsScreen(
    viewModel: ChannelViewModel,
    navController: NavHostController,
    onNavigateToNotificationFilter: () -> Unit,
    onNavigateToWifiMonitor: () -> Unit,
    onNavigateToCallsMonitor: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val config by viewModel.eventChannelConfig.collectAsStateWithLifecycle()
    val canReceiveSms by viewModel.canReceiveSms.collectAsStateWithLifecycle()
    val isMessagingSupported by viewModel.isMessagingSupported.collectAsStateWithLifecycle()
    val isCallsPermissionGranted by viewModel.isCallsPermissionGranted.collectAsStateWithLifecycle()
    val isCallingSupported by viewModel.isCallingSupported.collectAsStateWithLifecycle()
    val endpointUrlInput by viewModel.endpointUrlInput.collectAsStateWithLifecycle()
    val endpointUrlError by viewModel.endpointUrlError.collectAsStateWithLifecycle()
    val authTokenInput by viewModel.authTokenInput.collectAsStateWithLifecycle()
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // The Calls permission may be granted in Settings → Permissions while this screen is in the back stack
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshPhonePermissions()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { TopBarTitle(stringResource(R.string.event_channel_name)) },
                navigationIcon = { TopBarBackButton(onClick = onNavigateBack) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
        ) {
            item {
                OutlinedTextField(
                    value = endpointUrlInput,
                    onValueChange = { viewModel.updateEndpointUrl(it) },
                    label = { Text(stringResource(R.string.channel_endpoint_url_label)) },
                    isError = endpointUrlError != null,
                    supportingText = endpointUrlError?.let { { Text(it.resolve()) } },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                )
            }
            item {
                OutlinedTextField(
                    value = authTokenInput,
                    onValueChange = { viewModel.updateAuthToken(it) },
                    label = { Text(stringResource(R.string.channel_auth_token_label)) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                    visualTransformation =
                        if (tokenVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                Icon(
                                    if (tokenVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription =
                                        if (tokenVisible) {
                                            stringResource(R.string.channel_auth_token_hide)
                                        } else {
                                            stringResource(R.string.channel_auth_token_show)
                                        },
                                )
                            }
                            val clipLabel = stringResource(R.string.channel_auth_token_clip_label)
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText(clipLabel, authTokenInput)),
                                        )
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.channel_auth_token_copy),
                                )
                            }
                            IconButton(
                                onClick = { viewModel.generateNewAuthToken() },
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.channel_auth_token_generate),
                                )
                            }
                        }
                    },
                )
            }
            item {
                ListItem(
                    modifier =
                        Modifier.toggleable(
                            value = config.enabled,
                            role = Role.Switch,
                            onValueChange = { viewModel.updateChannelEnabled(it) },
                        ),
                    headlineContent = { Text(stringResource(R.string.channel_auto_start_label)) },
                    supportingContent = { Text(stringResource(R.string.channel_auto_start_description)) },
                    trailingContent = {
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = null,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        )
                    },
                )
            }
            item {
                Text(
                    stringResource(R.string.channel_event_sources_section),
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
                )
            }
            item {
                // The row opens the filter, so the switch is a control of its own, named after the row
                val notificationEvents = stringResource(R.string.channel_notification_events)
                ListItem(
                    headlineContent = { Text(notificationEvents) },
                    leadingContent = { Icon(Icons.Default.Notifications, contentDescription = null) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = config.notifications.enabled,
                                onCheckedChange = { viewModel.updateNotificationChannelEnabled(it) },
                                modifier = Modifier.semantics { contentDescription = notificationEvents },
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    },
                    modifier =
                        Modifier.clickable(
                            onClickLabel = stringResource(R.string.a11y_action_open),
                            onClick = onNavigateToNotificationFilter,
                        ),
                )
            }
            item {
                val wifiEvents = stringResource(R.string.channel_wifi_events)
                ListItem(
                    headlineContent = { Text(wifiEvents) },
                    leadingContent = { Icon(Icons.Default.Wifi, contentDescription = null) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = config.wifi.enabled,
                                onCheckedChange = { viewModel.updateWifiChannelEnabled(it) },
                                modifier = Modifier.semantics { contentDescription = wifiEvents },
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    },
                    modifier =
                        Modifier.clickable(
                            onClickLabel = stringResource(R.string.a11y_action_open),
                            onClick = onNavigateToWifiMonitor,
                        ),
                )
            }
            item {
                // A disabled switch still shows the stored value, and the row still opens Calls Monitor
                val callEvents = stringResource(R.string.channel_call_events)
                val callsRow = callsRowState(isCallingSupported, isCallsPermissionGranted)
                ListItem(
                    headlineContent = { Text(callEvents) },
                    supportingContent = callsRow.supportingText?.let { text -> { Text(stringResource(text)) } },
                    leadingContent = { Icon(Icons.Default.Call, contentDescription = null) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = config.calls.enabled,
                                onCheckedChange = { viewModel.updateCallsChannelEnabled(it) },
                                enabled = callsRow.switchEnabled,
                                modifier = Modifier.semantics { contentDescription = callEvents },
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    },
                    modifier =
                        Modifier.clickable(
                            onClickLabel = stringResource(R.string.a11y_action_open),
                            onClick = onNavigateToCallsMonitor,
                        ),
                )
            }
            item {
                val label = stringResource(R.string.channel_sms_events)
                val smsRow = smsRowState(isMessagingSupported, canReceiveSms)
                ListItem(
                    headlineContent = { Text(label) },
                    supportingContent = {
                        Column {
                            smsRow.supportingText?.let { text -> Text(stringResource(text)) }
                            Text(stringResource(R.string.channel_sms_warning))
                        }
                    },
                    leadingContent = { Icon(Icons.Default.Sms, contentDescription = null) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = config.smsEnabled,
                                enabled = smsRow.switchEnabled,
                                onCheckedChange = viewModel::updateSmsChannelEnabled,
                                modifier = Modifier.semantics { contentDescription = label },
                            )
                            // Reserve the same space as the other sources' arrow and its gap.
                            Spacer(Modifier.width(28.dp))
                        }
                    },
                )
            }
            geofenceEventSourceItem(navController)
        }
    }
}

/** The switch of the Calls or SMS row: whether it can be used, and the text saying why not (null when it can). */
internal data class EventRowState(
    val switchEnabled: Boolean,
    @StringRes val supportingText: Int?,
)

/** A device without calling wins over a missing Calls permission. */
internal fun callsRowState(
    callingSupported: Boolean,
    permitted: Boolean,
): EventRowState =
    when {
        !callingSupported -> EventRowState(false, R.string.channel_calls_not_supported)
        !permitted -> EventRowState(false, R.string.channel_calls_needs_permission)
        else -> EventRowState(true, null)
    }

/** A device without SMS messaging wins over a missing SMS permission. */
internal fun smsRowState(
    messagingSupported: Boolean,
    permitted: Boolean,
): EventRowState =
    when {
        !messagingSupported -> EventRowState(false, R.string.channel_sms_not_supported)
        !permitted -> EventRowState(false, R.string.channel_sms_needs_permission)
        else -> EventRowState(true, null)
    }
