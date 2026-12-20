@file:Suppress("FunctionNaming", "LongMethod")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermission
import com.danielealbano.androidremotecontrolmcp.data.model.OptionalToolPermissions
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ALL_TOOL_CATEGORIES
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ParamEntry
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolEntry
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.theme.WarningAmber
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpToolsSettingsScreen(
    onBack: () -> Unit,
    onNavigateToPermissions: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val serverStatus by viewModel.serverStatus.collectAsStateWithLifecycle()
    val perms by viewModel.toolPermissionsConfig.collectAsStateWithLifecycle()
    val cameraGranted by viewModel.isCameraPermissionGranted.collectAsStateWithLifecycle()
    val locationGranted by viewModel.isLocationPermissionGranted.collectAsStateWithLifecycle()
    val notificationListenerGranted by viewModel.isNotificationListenerEnabled.collectAsStateWithLifecycle()
    val microphoneGranted by viewModel.isMicrophonePermissionGranted.collectAsStateWithLifecycle()
    val contactsGranted by viewModel.isContactsPermissionGranted.collectAsStateWithLifecycle()
    val callsGranted by viewModel.isCallsPermissionGranted.collectAsStateWithLifecycle()
    val callingSupported by viewModel.isCallingSupported.collectAsStateWithLifecycle()
    val sms by viewModel.isSmsPermissionGranted.collectAsStateWithLifecycle()
    val messagingSupported by viewModel.isMessagingSupported.collectAsStateWithLifecycle()
    val calendarGranted by viewModel.isCalendarPermissionGranted.collectAsStateWithLifecycle()
    val appListStatus by viewModel.appListPermissionStatus.collectAsStateWithLifecycle()
    val controlsEnabled = serverStatus !is ServerStatus.Running && serverStatus !is ServerStatus.Starting

    // Refresh permissions on ON_RESUME — SAME pattern as PermissionsSettingsScreen.
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshPermissionStatus(context)
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val granted =
        remember(
            cameraGranted,
            microphoneGranted,
            locationGranted,
            notificationListenerGranted,
            contactsGranted,
            callsGranted,
            sms,
            calendarGranted,
            appListStatus,
        ) {
            OptionalToolPermissions.grantedPermissions(
                camera = cameraGranted,
                microphone = microphoneGranted,
                location = locationGranted,
                notificationListener = notificationListenerGranted,
                contacts = contactsGranted,
                calls = callsGranted,
                sms = sms,
                calendar = calendarGranted,
                appList = appListStatus?.allowsListing == true,
            )
        }
    val isGranted: (OptionalToolPermission) -> Boolean = { permission -> isPermissionGranted(permission, granted) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { TopBarTitle(stringResource(R.string.settings_mcp_tools_title)) },
            navigationIcon = { TopBarBackButton(onClick = onBack) },
            windowInsets = WindowInsets(0),
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                Text(
                    text = stringResource(R.string.settings_mcp_tools_restart_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            ALL_TOOL_CATEGORIES.forEach { category ->
                // Without calling, the calling tools are never registered, so they are not listed
                val tools =
                    category.tools.filter {
                        OptionalToolPermissions.isToolSupported(it.toolName, callingSupported, messagingSupported)
                    }
                // The category note covers a category whose tools are all hidden, else each hidden tool has its own
                val categoryHidden = isCategoryHiddenByPermissions(tools.map { it.toolName }, isGranted)
                item(key = "header_${category.header}") {
                    ToolCategoryHeader(
                        header = stringResource(category.header),
                        missingPermission = categoryHidden,
                        onNavigateToPermissions = onNavigateToPermissions,
                    )
                }
                items(tools, key = { it.toolName }) { tool ->
                    val toolGranted = OptionalToolPermissions.permissionForTool(tool.toolName)?.let(isGranted) != false
                    ToolRow(
                        tool = tool,
                        perms = perms,
                        controlsEnabled = controlsEnabled,
                        toolGranted = toolGranted,
                        showPermissionNote = !toolGranted && !categoryHidden,
                        isGranted = isGranted,
                        onNavigateToPermissions = onNavigateToPermissions,
                        onToolToggle = viewModel::updateToolEnabled,
                        onParamToggle = viewModel::updateParamEnabled,
                    )
                }
            }
        }
    }
}

/** Whether [permission] is among [granted], built by [OptionalToolPermissions.grantedPermissions]. */
internal fun isPermissionGranted(
    permission: OptionalToolPermission,
    granted: Set<OptionalToolPermission>,
): Boolean = permission in granted

/** Whether every one of [toolNames] needs a permission that is not [isGranted], so the whole category is hidden. */
internal fun isCategoryHiddenByPermissions(
    toolNames: List<String>,
    isGranted: (OptionalToolPermission) -> Boolean,
): Boolean =
    toolNames.isNotEmpty() &&
        toolNames.all { name -> OptionalToolPermissions.permissionForTool(name)?.let { !isGranted(it) } == true }

@Composable
private fun ToolCategoryHeader(
    header: String,
    missingPermission: Boolean,
    onNavigateToPermissions: () -> Unit,
) {
    // Match the warning triangle to the header text size (respects font scaling).
    val warningIconSize =
        with(LocalDensity.current) {
            MaterialTheme.typography.titleMedium.fontSize
                .toDp()
        }
    if (!missingPermission) {
        Text(
            text = header,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
        return
    }
    Column(
        modifier =
            Modifier.clickable(onClickLabel = stringResource(R.string.a11y_action_open_permissions)) {
                onNavigateToPermissions()
            },
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = header,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp),
            )
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = WarningAmber,
                modifier = Modifier.size(warningIconSize),
            )
        }
        Text(
            text = stringResource(R.string.settings_mcp_tools_missing_permission),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun ToolRow(
    tool: ToolEntry,
    perms: ToolPermissionsConfig,
    controlsEnabled: Boolean,
    toolGranted: Boolean,
    showPermissionNote: Boolean,
    isGranted: (OptionalToolPermission) -> Boolean,
    onNavigateToPermissions: () -> Unit,
    onToolToggle: (String, Boolean) -> Unit,
    onParamToggle: (String, String, Boolean) -> Unit,
) {
    val toolEnabled = perms.isToolEnabled(tool.toolName)
    val switchEnabled = controlsEnabled && toolGranted
    val onToggle: (Boolean) -> Unit = { onToolToggle(tool.toolName, it) }
    val openPermissions = stringResource(R.string.a11y_action_open_permissions)
    val toolName = stringResource(tool.displayName)
    ListItem(
        headlineContent = { Text(toolName) },
        // Without its permission, in a category whose other tools need none, the row opens the permission settings
        // and the switch stands alone, named after the row, as in ToolParamRow; otherwise the whole row toggles
        modifier =
            if (showPermissionNote) {
                Modifier.clickable(onClickLabel = openPermissions) { onNavigateToPermissions() }
            } else {
                Modifier.toggleable(
                    value = toolEnabled,
                    enabled = switchEnabled,
                    role = Role.Switch,
                    onValueChange = onToggle,
                )
            },
        leadingContent =
            if (showPermissionNote) {
                { Icon(imageVector = Icons.Default.Warning, contentDescription = null, tint = WarningAmber) }
            } else {
                null
            },
        supportingContent =
            if (showPermissionNote) {
                {
                    Text(
                        text = stringResource(R.string.settings_mcp_tools_tool_missing_permission),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                null
            },
        trailingContent = {
            Switch(
                checked = toolEnabled,
                onCheckedChange = if (showPermissionNote) onToggle else null,
                enabled = switchEnabled,
                modifier =
                    if (showPermissionNote) {
                        Modifier.semantics { contentDescription = toolName }
                    } else {
                        Modifier.minimumInteractiveComponentSize()
                    },
            )
        },
    )
    if (toolEnabled) {
        tool.params.forEach { param ->
            ToolParamRow(
                toolName = tool.toolName,
                param = param,
                perms = perms,
                controlsEnabled = controlsEnabled,
                toolGranted = toolGranted,
                isGranted = isGranted,
                onNavigateToPermissions = onNavigateToPermissions,
                onParamToggle = onParamToggle,
            )
        }
    }
}

@Composable
private fun ToolParamRow(
    toolName: String,
    param: ParamEntry,
    perms: ToolPermissionsConfig,
    controlsEnabled: Boolean,
    toolGranted: Boolean,
    isGranted: (OptionalToolPermission) -> Boolean,
    onNavigateToPermissions: () -> Unit,
    onParamToggle: (String, String, Boolean) -> Unit,
) {
    val paramPermission = OptionalToolPermissions.permissionForParam(toolName, param.paramName)
    val paramGranted = paramPermission == null || isGranted(paramPermission)
    val showParamNote = toolGranted && !paramGranted
    val leadingIcon: (@Composable () -> Unit)? =
        if (showParamNote) {
            { Icon(imageVector = Icons.Default.Warning, contentDescription = null, tint = WarningAmber) }
        } else {
            null
        }
    val supportingNote: (@Composable () -> Unit)? =
        if (showParamNote) {
            {
                Text(
                    text = stringResource(R.string.settings_mcp_tools_param_missing_permission),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            null
        }
    val paramEnabled = perms.isParamEnabled(toolName, param.paramName)
    val switchEnabled = controlsEnabled && toolGranted && paramGranted
    val onToggle: (Boolean) -> Unit = { onParamToggle(toolName, param.paramName, it) }
    val openPermissions = stringResource(R.string.a11y_action_open_permissions)
    val paramName = stringResource(param.displayName)
    ListItem(
        headlineContent = { Text(paramName) },
        // Without its permission the row opens the permission settings and the switch stands alone, named after the
        // row; otherwise the whole row toggles
        modifier =
            if (showParamNote) {
                Modifier.padding(start = 32.dp).clickable(onClickLabel = openPermissions) { onNavigateToPermissions() }
            } else {
                Modifier.padding(start = 32.dp).toggleable(
                    value = paramEnabled,
                    enabled = switchEnabled,
                    role = Role.Switch,
                    onValueChange = onToggle,
                )
            },
        leadingContent = leadingIcon,
        supportingContent = supportingNote,
        trailingContent = {
            Switch(
                checked = paramEnabled,
                onCheckedChange = if (showParamNote) onToggle else null,
                enabled = switchEnabled,
                modifier =
                    if (showParamNote) {
                        Modifier.semantics { contentDescription = paramName }
                    } else {
                        Modifier.minimumInteractiveComponentSize()
                    },
            )
        },
    )
}
