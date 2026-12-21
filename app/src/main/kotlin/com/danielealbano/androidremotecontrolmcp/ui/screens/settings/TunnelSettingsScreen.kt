@file:Suppress("FunctionNaming", "LongMethod")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerStatus
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.data.model.toUiText
import com.danielealbano.androidremotecontrolmcp.mcp.ListenerSettingsCheck
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.ArcTunnelRenewalViewModel
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.ArcTunnelViewModel
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.MainViewModel
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import kotlinx.coroutines.launch

private const val STATUS_INDICATOR_SIZE_DP = 16

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TunnelSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = hiltViewModel(),
    arcViewModel: ArcTunnelViewModel = hiltViewModel(),
    arcRenewalViewModel: ArcTunnelRenewalViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val serverConfig by viewModel.serverConfig.collectAsStateWithLifecycle()
    val serverStatus by viewModel.serverStatus.collectAsStateWithLifecycle()
    val tunnelStatus by viewModel.tunnelStatus.collectAsStateWithLifecycle()
    val ngrokAuthtokenInput by viewModel.ngrokAuthtokenInput.collectAsStateWithLifecycle()
    val ngrokDomainInput by viewModel.ngrokDomainInput.collectAsStateWithLifecycle()
    val cloudflareTokenInput by viewModel.cloudflareTokenInput.collectAsStateWithLifecycle()
    val cloudflareExtraArgsInput by viewModel.cloudflareExtraArgsInput.collectAsStateWithLifecycle()
    val cloudflareRunArgsInput by viewModel.cloudflareRunArgsInput.collectAsStateWithLifecycle()
    val tunnelLocalPortInput by viewModel.tunnelLocalPortInput.collectAsStateWithLifecycle()
    val tunnelLocalPortError by viewModel.tunnelLocalPortError.collectAsStateWithLifecycle()
    val listenerCheck by viewModel.listenerCheck.collectAsStateWithLifecycle()

    val isEnabled =
        serverStatus !is ServerStatus.Running &&
            serverStatus !is ServerStatus.Starting
    val arcSelected = serverConfig.tunnelProvider == TunnelProviderType.ARC_TUNNEL

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { TopBarTitle(stringResource(R.string.settings_tunnel_title)) },
            navigationIcon = { TopBarBackButton(onClick = onBack) },
            windowInsets = WindowInsets(0),
        )
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
        ) {
            if (serverConfig.httpsEnabled && arcSelected) {
                Text(
                    text = stringResource(R.string.remote_access_https_note_arc_tunnel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }

            // Tunnel Enable/Disable Toggle
            Row(
                modifier =
                    Modifier.fillMaxWidth().toggleable(
                        value = serverConfig.tunnelEnabled,
                        enabled = isEnabled,
                        role = Role.Switch,
                        onValueChange = { on ->
                            viewModel.updateTunnelEnabled(on)
                            if (on && arcSelected) arcViewModel.requestEnrollment()
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.remote_access_enabled_label),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = serverConfig.tunnelEnabled,
                    onCheckedChange = null,
                    enabled = isEnabled,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Tunnel Provider Selector
            Text(
                text = stringResource(R.string.remote_access_provider_label),
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Column(modifier = Modifier.selectableGroup()) {
                TunnelProviderType.entries.forEach { provider ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = provider == serverConfig.tunnelProvider,
                                    onClick = { viewModel.updateTunnelProvider(provider) },
                                    role = Role.RadioButton,
                                    enabled = isEnabled,
                                ).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = provider == serverConfig.tunnelProvider,
                            onClick = null,
                            enabled = isEnabled,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (provider == TunnelProviderType.ARC_TUNNEL) {
                            Column {
                                Text(
                                    text = stringResource(R.string.remote_access_provider_arc_tunnel),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.remote_access_provider_arc_tunnel_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Text(text = providerTitle(provider), style = MaterialTheme.typography.bodyLarge)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = providerDescription(provider),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Cloudflare mode selector (Free vs Token)
            AnimatedVisibility(
                visible = serverConfig.tunnelProvider == TunnelProviderType.CLOUDFLARE,
            ) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    CloudflareModeSelector(
                        selectedMode = serverConfig.cloudflareTunnelMode,
                        enabled = isEnabled,
                        onModeSelected = viewModel::updateCloudflareTunnelMode,
                    )
                }
            }

            // Cloudflare token-mode fields
            AnimatedVisibility(
                visible =
                    serverConfig.tunnelProvider == TunnelProviderType.CLOUDFLARE &&
                        serverConfig.cloudflareTunnelMode == CloudflareTunnelMode.TOKEN,
            ) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    CloudflareTokenFields(
                        token = cloudflareTokenInput,
                        serviceUrl = tunnelForwardUrl(serverConfig),
                        enabled = isEnabled,
                        onTokenChange = viewModel::updateCloudflareTunnelToken,
                    )
                }
            }

            // Cloudflare extra arguments
            AnimatedVisibility(
                visible = serverConfig.tunnelProvider == TunnelProviderType.CLOUDFLARE,
            ) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (serverConfig.cloudflareTunnelMode == CloudflareTunnelMode.TOKEN) {
                        CloudflareTokenArgsFields(
                            beforeRunArgs = cloudflareExtraArgsInput,
                            afterRunArgs = cloudflareRunArgsInput,
                            enabled = isEnabled,
                            onBeforeRunArgsChange = viewModel::updateCloudflareTunnelExtraArgs,
                            onAfterRunArgsChange = viewModel::updateCloudflareTunnelRunArgs,
                        )
                    } else {
                        CloudflareExtraArgsField(
                            extraArgs = cloudflareExtraArgsInput,
                            enabled = isEnabled,
                            onExtraArgsChange = viewModel::updateCloudflareTunnelExtraArgs,
                        )
                    }
                }
            }

            // ngrok-specific fields
            AnimatedVisibility(visible = serverConfig.tunnelProvider == TunnelProviderType.NGROK) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    NgrokConfigFields(
                        authtoken = ngrokAuthtokenInput,
                        domain = ngrokDomainInput,
                        enabled = isEnabled,
                        onAuthtokenChange = viewModel::updateNgrokAuthtoken,
                        onDomainChange = viewModel::updateNgrokDomain,
                    )
                }
            }

            // Cloudflare and ngrok forward to http://localhost:<tunnel local port>
            AnimatedVisibility(visible = !arcSelected) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    val portError = tunnelLocalPortFieldError(tunnelLocalPortError, listenerCheck)
                    val forwardUrl = tunnelForwardUrl(serverConfig)
                    OutlinedTextField(
                        value = tunnelLocalPortInput,
                        onValueChange = viewModel::updateTunnelLocalPort,
                        label = { Text(stringResource(R.string.remote_access_tunnel_local_port_label)) },
                        isError = portError != null,
                        supportingText = {
                            Text(
                                portError?.resolve()
                                    ?: stringResource(R.string.remote_access_tunnel_local_port_hint, forwardUrl),
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        enabled = isEnabled,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            AnimatedVisibility(visible = arcSelected) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    ArcTunnelSettingsSection(
                        tunnelEnabled = serverConfig.tunnelEnabled,
                        enabled = isEnabled,
                        ctCheckEnabled = serverConfig.arcTunnelCtCheckEnabled,
                        statusCheckEnabled = serverConfig.arcTunnelStatusCheckEnabled,
                        onStopServer = { viewModel.stopServer(context) },
                        viewModel = arcViewModel,
                        renewalViewModel = arcRenewalViewModel,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            TunnelStatusIndicator(status = tunnelStatus)
        }
    }
}

/**
 * Where Cloudflare and ngrok forward, also the service URL to enter in the Cloudflare dashboard for a token-mode
 * tunnel. Digits as ASCII whatever the locale: it is a URL to type.
 */
internal fun tunnelForwardUrl(config: ServerConfig): String = "http://localhost:${config.tunnelLocalPort}"

/** The tunnel local port field's error: the input's own first, then the listener check's. */
internal fun tunnelLocalPortFieldError(
    inputError: UiText?,
    check: ListenerSettingsCheck,
): UiText? = inputError ?: check.tunnelPortError?.toUiText()

@Composable
private fun providerTitle(provider: TunnelProviderType): String =
    when (provider) {
        TunnelProviderType.ARC_TUNNEL -> stringResource(R.string.remote_access_provider_arc_tunnel)
        TunnelProviderType.CLOUDFLARE -> stringResource(R.string.remote_access_provider_cloudflare)
        TunnelProviderType.NGROK -> stringResource(R.string.remote_access_provider_ngrok)
    }

@Composable
private fun providerDescription(provider: TunnelProviderType): String =
    when (provider) {
        TunnelProviderType.ARC_TUNNEL -> stringResource(R.string.remote_access_provider_arc_tunnel_desc)
        TunnelProviderType.CLOUDFLARE -> stringResource(R.string.remote_access_provider_cloudflare_desc)
        TunnelProviderType.NGROK -> stringResource(R.string.remote_access_provider_ngrok_desc)
    }

@Composable
private fun NgrokConfigFields(
    authtoken: String,
    domain: String,
    enabled: Boolean,
    onAuthtokenChange: (String) -> Unit,
    onDomainChange: (String) -> Unit,
) {
    var showAuthtoken by remember { mutableStateOf(false) }

    Column {
        Text(
            text = stringResource(R.string.remote_access_ngrok_authtoken_label),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = authtoken,
            onValueChange = onAuthtokenChange,
            singleLine = true,
            enabled = enabled,
            visualTransformation =
                if (showAuthtoken) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
            trailingIcon = {
                IconButton(
                    onClick = { showAuthtoken = !showAuthtoken },
                ) {
                    Icon(
                        imageVector =
                            if (showAuthtoken) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                        contentDescription =
                            if (showAuthtoken) {
                                stringResource(R.string.remote_access_ngrok_authtoken_hide)
                            } else {
                                stringResource(R.string.remote_access_ngrok_authtoken_show)
                            },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.remote_access_ngrok_domain_label),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = domain,
            onValueChange = onDomainChange,
            singleLine = true,
            enabled = enabled,
            placeholder = {
                Text(text = stringResource(R.string.remote_access_ngrok_domain_hint))
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CloudflareModeSelector(
    selectedMode: CloudflareTunnelMode,
    enabled: Boolean,
    onModeSelected: (CloudflareTunnelMode) -> Unit,
) {
    Text(
        text = stringResource(R.string.remote_access_cloudflare_mode_label),
        style = MaterialTheme.typography.labelLarge,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Column(modifier = Modifier.selectableGroup()) {
        CloudflareTunnelMode.entries.forEach { mode ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = mode == selectedMode,
                            onClick = { onModeSelected(mode) },
                            role = Role.RadioButton,
                            enabled = enabled,
                        ).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = mode == selectedMode,
                    onClick = null,
                    enabled = enabled,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text =
                        when (mode) {
                            CloudflareTunnelMode.FREE -> {
                                stringResource(R.string.remote_access_cloudflare_mode_free)
                            }

                            CloudflareTunnelMode.TOKEN -> {
                                stringResource(R.string.remote_access_cloudflare_mode_token)
                            }
                        },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text =
                        when (mode) {
                            CloudflareTunnelMode.FREE -> {
                                stringResource(R.string.remote_access_cloudflare_mode_free_desc)
                            }

                            CloudflareTunnelMode.TOKEN -> {
                                stringResource(R.string.remote_access_cloudflare_mode_token_desc)
                            }
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CloudflareTokenFields(
    token: String,
    serviceUrl: String,
    enabled: Boolean,
    onTokenChange: (String) -> Unit,
) {
    var showToken by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    Column {
        Text(
            text = stringResource(R.string.remote_access_cloudflare_token_label),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = token,
            onValueChange = onTokenChange,
            singleLine = true,
            enabled = enabled,
            visualTransformation =
                if (showToken) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(
                        imageVector =
                            if (showToken) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                        contentDescription =
                            if (showToken) {
                                stringResource(R.string.config_token_hide)
                            } else {
                                stringResource(R.string.config_token_show)
                            },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.remote_access_cloudflare_service_url_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = serviceUrl,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            val clipLabel = stringResource(R.string.remote_access_cloudflare_service_url_clip_label)
            IconButton(
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, serviceUrl)))
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.remote_access_cloudflare_service_url_copy),
                )
            }
        }
    }
}

@Composable
private fun CloudflareExtraArgsField(
    extraArgs: String,
    enabled: Boolean,
    onExtraArgsChange: (String) -> Unit,
) {
    Column {
        Text(
            text = stringResource(R.string.remote_access_cloudflare_extra_args_label),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = extraArgs,
            onValueChange = onExtraArgsChange,
            singleLine = true,
            enabled = enabled,
            placeholder = {
                Text(text = stringResource(R.string.remote_access_cloudflare_extra_args_hint))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.remote_access_cloudflare_extra_args_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CloudflareTokenArgsFields(
    beforeRunArgs: String,
    afterRunArgs: String,
    enabled: Boolean,
    onBeforeRunArgsChange: (String) -> Unit,
    onAfterRunArgsChange: (String) -> Unit,
) {
    Column {
        Text(
            text = stringResource(R.string.remote_access_cloudflare_extra_args_label),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.remote_access_cloudflare_cmd_prefix),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = beforeRunArgs,
            onValueChange = onBeforeRunArgsChange,
            label = { Text(text = stringResource(R.string.remote_access_cloudflare_before_run_args_label)) },
            singleLine = true,
            enabled = enabled,
            placeholder = {
                Text(text = stringResource(R.string.remote_access_cloudflare_extra_args_hint))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.remote_access_cloudflare_cmd_run_token),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = afterRunArgs,
            onValueChange = onAfterRunArgsChange,
            label = { Text(text = stringResource(R.string.remote_access_cloudflare_after_run_args_label)) },
            singleLine = true,
            enabled = enabled,
            placeholder = {
                Text(text = stringResource(R.string.remote_access_cloudflare_run_args_hint))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.remote_access_cloudflare_token_extra_args_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TunnelStatusIndicator(
    status: TunnelStatus,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (status) {
            is TunnelStatus.Disconnected -> {
                Text(
                    text = stringResource(R.string.remote_access_status_disconnected),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is TunnelStatus.Connecting -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(STATUS_INDICATOR_SIZE_DP.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.remote_access_status_connecting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            is TunnelStatus.Connected -> {
                Text(
                    text = stringResource(R.string.remote_access_status_connected),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            is TunnelStatus.Error -> {
                Text(
                    text = stringResource(R.string.remote_access_status_error, status.message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
