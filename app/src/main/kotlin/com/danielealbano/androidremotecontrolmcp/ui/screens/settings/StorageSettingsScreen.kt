@file:Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinAccessLevel
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinStorageLocation
import com.danielealbano.androidremotecontrolmcp.data.model.StorageLocation
import com.danielealbano.androidremotecontrolmcp.services.storage.StorageLocationProvider
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.components.UnlimitedSwitchRow
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.MainViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val serverConfig by viewModel.serverConfig.collectAsStateWithLifecycle()
    val storageLocations by viewModel.storageLocations.collectAsStateWithLifecycle()
    val fileSizeLimitInput by viewModel.fileSizeLimitInput.collectAsStateWithLifecycle()
    val fileSizeLimitError by viewModel.fileSizeLimitError.collectAsStateWithLifecycle()
    val downloadTimeoutInput by viewModel.downloadTimeoutInput.collectAsStateWithLifecycle()
    val downloadTimeoutError by viewModel.downloadTimeoutError.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    val resources = LocalResources.current
    LaunchedEffect(Unit) {
        viewModel.storageError.collect { message ->
            snackbarHostState.showSnackbar(message.resolve(resources))
        }
    }

    // Dialog state
    var showAddDialog by remember { mutableStateOf(false) }
    var addDialogDescription by remember { mutableStateOf("") }
    var addDialogSelectedUri by remember { mutableStateOf<Uri?>(null) }
    var addDialogSelectedName by remember { mutableStateOf<String?>(null) }
    var addDialogDuplicateError by remember { mutableStateOf(false) }
    var addDialogDuplicateChecking by remember { mutableStateOf(false) }

    var showEditDialog by remember { mutableStateOf(false) }
    var editDialogLocation by remember { mutableStateOf<StorageLocation?>(null) }
    var editDialogDescription by remember { mutableStateOf("") }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteDialogLocation by remember { mutableStateOf<StorageLocation?>(null) }

    val scope = rememberCoroutineScope()

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { _ -> viewModel.refreshStorageLocations() }

    val unknownLocationName = stringResource(R.string.storage_location_unknown_name)
    val documentTreeLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                addDialogSelectedUri = uri
                val docFile = DocumentFile.fromTreeUri(context, uri)
                addDialogSelectedName = docFile?.name ?: uri.lastPathSegment ?: unknownLocationName
                addDialogDuplicateChecking = true
                addDialogDuplicateError = false
                scope.launch {
                    addDialogDuplicateError = viewModel.isDuplicateTreeUri(uri)
                    addDialogDuplicateChecking = false
                }
            }
        }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { TopBarTitle(stringResource(R.string.settings_storage_title)) },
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
                val builtinLocations = storageLocations.filter { it.isBuiltin }
                val userLocations = storageLocations.filter { !it.isBuiltin }

                // ── Built-in Locations Section ──────────────────────────────
                Text(
                    text = stringResource(R.string.storage_builtin_locations_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.storage_builtin_locations_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(12.dp))

                builtinLocations.forEach { location ->
                    val builtin = BuiltinStorageLocation.fromLocationId(location.id)
                    val readMediaPermissions =
                        builtin
                            ?.collections
                            ?.mapNotNull { it.readMediaPermission }
                            ?.distinct()
                            .orEmpty()
                    val requestPermissions = builtinRequestPermissions(builtin)
                    BuiltinStorageLocationRow(
                        location = location,
                        accessLevel = location.accessLevel,
                        readMediaPermissions = readMediaPermissions,
                        requestPermissions = requestPermissions,
                        onAllowWriteChange = { enabled ->
                            viewModel.updateLocationAllowWrite(location.id, enabled)
                        },
                        onAllowDeleteChange = { enabled ->
                            viewModel.updateLocationAllowDelete(location.id, enabled)
                        },
                        onRequestPermission = { permissions ->
                            permissionLauncher.launch(permissions.toTypedArray())
                        },
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))

                // ── User Locations Section ──────────────────────────────────
                Text(
                    text = stringResource(R.string.storage_user_locations_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.storage_locations_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(onClick = {
                    addDialogDescription = ""
                    addDialogSelectedUri = null
                    addDialogSelectedName = null
                    addDialogDuplicateError = false
                    addDialogDuplicateChecking = false
                    showAddDialog = true
                }) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.storage_location_add_button))
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (userLocations.isEmpty()) {
                    Text(
                        text = stringResource(R.string.storage_location_no_locations),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    userLocations.forEach { location ->
                        StorageLocationRow(
                            location = location,
                            onEdit = {
                                editDialogLocation = location
                                editDialogDescription = location.description
                                showEditDialog = true
                            },
                            onDelete = {
                                deleteDialogLocation = location
                                showDeleteDialog = true
                            },
                            onAllowWriteChange = { enabled ->
                                viewModel.updateLocationAllowWrite(location.id, enabled)
                            },
                            onAllowDeleteChange = { enabled ->
                                viewModel.updateLocationAllowDelete(location.id, enabled)
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = fileSizeLimitInput,
                    onValueChange = viewModel::updateFileSizeLimit,
                    label = { Text(stringResource(R.string.storage_file_size_limit_label)) },
                    isError = fileSizeLimitError != null,
                    supportingText = fileSizeLimitError?.let { { Text(it.resolve()) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    enabled = !serverConfig.fileSizeLimitUnlimited,
                    modifier = Modifier.fillMaxWidth(),
                )

                UnlimitedSwitchRow(
                    checked = serverConfig.fileSizeLimitUnlimited,
                    onCheckedChange = viewModel::updateFileSizeLimitUnlimited,
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = downloadTimeoutInput,
                    onValueChange = viewModel::updateDownloadTimeout,
                    label = { Text(stringResource(R.string.storage_download_timeout_label)) },
                    isError = downloadTimeoutError != null,
                    supportingText = downloadTimeoutError?.let { { Text(it.resolve()) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    enabled = !serverConfig.downloadTimeoutUnlimited,
                    modifier = Modifier.fillMaxWidth(),
                )

                UnlimitedSwitchRow(
                    checked = serverConfig.downloadTimeoutUnlimited,
                    onCheckedChange = viewModel::updateDownloadTimeoutUnlimited,
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier =
                        Modifier.fillMaxWidth().toggleable(
                            value = serverConfig.allowHttpDownloads,
                            role = Role.Switch,
                            onValueChange = viewModel::updateAllowHttpDownloads,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.storage_allow_http_downloads_label),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.storage_allow_http_downloads_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = serverConfig.allowHttpDownloads,
                        onCheckedChange = null,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier =
                        Modifier.fillMaxWidth().toggleable(
                            value = serverConfig.allowUnverifiedHttpsCerts,
                            role = Role.Switch,
                            onValueChange = viewModel::updateAllowUnverifiedHttpsCerts,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.storage_allow_unverified_https_label),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.storage_allow_unverified_https_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = serverConfig.allowUnverifiedHttpsCerts,
                        onCheckedChange = null,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier =
                        Modifier.fillMaxWidth().toggleable(
                            value = serverConfig.blockLocalNetworkDownloads,
                            role = Role.Switch,
                            onValueChange = viewModel::updateBlockLocalNetworkDownloads,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.storage_block_local_network_downloads_label),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.storage_block_local_network_downloads_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = serverConfig.blockLocalNetworkDownloads,
                        onCheckedChange = null,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // Add Storage Location Dialog
    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(stringResource(R.string.storage_location_add_dialog_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = addDialogDescription,
                        onValueChange = { newValue ->
                            if (newValue.length <= StorageLocationProvider.MAX_DESCRIPTION_LENGTH) {
                                addDialogDescription = newValue
                            }
                        },
                        label = { Text(stringResource(R.string.storage_location_add_dialog_description_label)) },
                        placeholder = { Text(stringResource(R.string.storage_location_add_dialog_description_hint)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    R.string.storage_location_description_counter,
                                    addDialogDescription.length,
                                    StorageLocationProvider.MAX_DESCRIPTION_LENGTH,
                                ),
                            )
                        },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { documentTreeLauncher.launch(null) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.storage_location_add_dialog_browse))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (addDialogSelectedName != null) {
                        Text(
                            text =
                                stringResource(
                                    R.string.storage_location_add_dialog_selected,
                                    addDialogSelectedName!!,
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.storage_location_add_dialog_no_selection),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (addDialogDuplicateError) {
                        Text(
                            text = stringResource(R.string.storage_location_add_dialog_duplicate),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        addDialogSelectedUri?.let { uri ->
                            viewModel.addLocation(uri, addDialogDescription)
                        }
                        showAddDialog = false
                    },
                    enabled =
                        addDialogSelectedUri != null &&
                            !addDialogDuplicateError &&
                            !addDialogDuplicateChecking,
                ) {
                    Text(stringResource(R.string.storage_location_add_dialog_add))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(stringResource(R.string.storage_location_add_dialog_cancel))
                }
            },
        )
    }

    // Edit Description Dialog
    if (showEditDialog) {
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text(stringResource(R.string.storage_location_edit_dialog_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = editDialogDescription,
                        onValueChange = { newValue ->
                            if (newValue.length <= StorageLocationProvider.MAX_DESCRIPTION_LENGTH) {
                                editDialogDescription = newValue
                            }
                        },
                        label = { Text(stringResource(R.string.storage_location_add_dialog_description_label)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    R.string.storage_location_description_counter,
                                    editDialogDescription.length,
                                    StorageLocationProvider.MAX_DESCRIPTION_LENGTH,
                                ),
                            )
                        },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        editDialogLocation?.let { location ->
                            viewModel.updateLocationDescription(location.id, editDialogDescription)
                        }
                        showEditDialog = false
                    },
                ) {
                    Text(stringResource(R.string.storage_location_edit_dialog_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) {
                    Text(stringResource(R.string.storage_location_add_dialog_cancel))
                }
            },
        )
    }

    // Delete Confirmation Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.storage_location_delete_dialog_title)) },
            text = {
                deleteDialogLocation?.let { location ->
                    Text(
                        stringResource(R.string.storage_location_delete_dialog_message, location.name),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteDialogLocation?.let { location ->
                            viewModel.removeLocation(location.id)
                        }
                        showDeleteDialog = false
                    },
                ) {
                    Text(
                        text = stringResource(R.string.storage_location_delete_dialog_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.storage_location_delete_dialog_cancel))
                }
            },
        )
    }
}

@Suppress("LongMethod")
@Composable
private fun StorageLocationRow(
    location: StorageLocation,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAllowWriteChange: (Boolean) -> Unit,
    onAllowDeleteChange: (Boolean) -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = location.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = location.path,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (location.description.isNotEmpty()) {
                    Text(
                        text = location.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontStyle = FontStyle.Italic,
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.storage_location_edit_description_of, location.name),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.storage_location_remove_named, location.name),
                )
            }
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 0.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Spoken with the location's name, on the label (the row reads it): rows of several locations look alike
            val allowWriteOn = stringResource(R.string.storage_location_allow_write_on, location.name)
            Row(
                modifier =
                    Modifier.toggleable(
                        value = location.allowWrite,
                        role = Role.Switch,
                        onValueChange = onAllowWriteChange,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.storage_location_allow_write_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = allowWriteOn },
                )
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = location.allowWrite,
                    onCheckedChange = null,
                )
            }
            val allowDeleteOn = stringResource(R.string.storage_location_allow_delete_on, location.name)
            Row(
                modifier =
                    Modifier.toggleable(
                        value = location.allowDelete,
                        role = Role.Switch,
                        onValueChange = onAllowDeleteChange,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.storage_location_allow_delete_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = allowDeleteOn },
                )
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = location.allowDelete,
                    onCheckedChange = null,
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun BuiltinStorageLocationRow(
    location: StorageLocation,
    accessLevel: BuiltinAccessLevel?,
    readMediaPermissions: List<String>,
    requestPermissions: List<String>,
    onAllowWriteChange: (Boolean) -> Unit,
    onAllowDeleteChange: (Boolean) -> Unit,
    onRequestPermission: (List<String>) -> Unit,
) {
    val label = storageLocationLabel(location, LocalResources.current)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = location.path,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Spoken with the location's name, on the label (the row reads it): rows of several locations look alike
            val allowWriteOn = stringResource(R.string.storage_location_allow_write_on, label)
            Row(
                modifier =
                    Modifier.toggleable(
                        value = location.allowWrite,
                        role = Role.Switch,
                        onValueChange = onAllowWriteChange,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.storage_location_allow_write_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = allowWriteOn },
                )
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = location.allowWrite,
                    onCheckedChange = null,
                )
            }
            val allowDeleteOn = stringResource(R.string.storage_location_allow_delete_on, label)
            Row(
                modifier =
                    Modifier.toggleable(
                        value = location.allowDelete,
                        role = Role.Switch,
                        onValueChange = onAllowDeleteChange,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.storage_location_allow_delete_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = allowDeleteOn },
                )
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = location.allowDelete,
                    onCheckedChange = null,
                )
            }
        }
        if (readMediaPermissions.isNotEmpty()) {
            OutlinedButton(
                onClick = { onRequestPermission(requestPermissions) },
                enabled = builtinGrantButtonEnabled(accessLevel),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(builtinGrantButtonLabelRes(accessLevel)))
            }
        }
    }
}

/** Permissions to request for a builtin location's grant button. */
internal fun builtinRequestPermissions(builtin: BuiltinStorageLocation?): List<String> {
    val readMediaPermissions =
        builtin
            ?.collections
            ?.mapNotNull { it.readMediaPermission }
            ?.distinct()
            .orEmpty()
    return if (builtin?.collections?.any { it.isVisual } == true) {
        readMediaPermissions + android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    } else {
        readMediaPermissions
    }
}

/** The grant button is disabled only when full access is already granted. */
internal fun builtinGrantButtonEnabled(level: BuiltinAccessLevel?): Boolean = level != BuiltinAccessLevel.FULL

@StringRes
internal fun builtinGrantButtonLabelRes(accessLevel: BuiltinAccessLevel?): Int =
    when (accessLevel) {
        BuiltinAccessLevel.FULL -> R.string.storage_builtin_all_files_granted
        BuiltinAccessLevel.PARTIAL -> R.string.storage_builtin_manage_access
        else -> R.string.storage_builtin_grant_all_files
    }
