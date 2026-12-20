@file:Suppress("FunctionNaming", "LongMethod", "MagicNumber", "LongParameterList")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.MainViewModel
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions
import com.danielealbano.androidremotecontrolmcp.utils.PermissionUtils

@Composable
private fun enabledColor(): Color = if (isSystemInDarkTheme()) Color(0xFF81C784) else Color(0xFF4CAF50)

@Composable
private fun disabledColor(): Color = if (isSystemInDarkTheme()) Color(0xFFEF5350) else Color(0xFFF44336)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsSettingsScreen(
    onBack: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestMicrophonePermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onRequestCallsPermission: () -> Unit,
    onRequestSmsPermission: () -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onRequestAppListPermission: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val isNotificationPermissionGranted by viewModel.isNotificationPermissionGranted.collectAsStateWithLifecycle()
    val isNotificationListenerEnabled by viewModel.isNotificationListenerEnabled.collectAsStateWithLifecycle()
    val isCameraPermissionGranted by viewModel.isCameraPermissionGranted.collectAsStateWithLifecycle()
    val isMicrophonePermissionGranted by viewModel.isMicrophonePermissionGranted.collectAsStateWithLifecycle()
    val isLocationPermissionGranted by viewModel.isLocationPermissionGranted.collectAsStateWithLifecycle()
    val isContactsPermissionGranted by viewModel.isContactsPermissionGranted.collectAsStateWithLifecycle()
    val isCallsPermissionGranted by viewModel.isCallsPermissionGranted.collectAsStateWithLifecycle()
    val smsGranted by viewModel.isSmsPermissionGranted.collectAsStateWithLifecycle()
    val isCalendarPermissionGranted by viewModel.isCalendarPermissionGranted.collectAsStateWithLifecycle()

    // Refresh permissions on ON_RESUME
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshPermissionStatus(context)
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { TopBarTitle(stringResource(R.string.settings_permissions_title)) },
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
            // ---- Required ----
            PermissionSectionHeader(
                title = stringResource(R.string.permission_section_required_title),
                subtitle = stringResource(R.string.permission_section_required_subtitle),
            )
            PermissionRow(
                label = stringResource(R.string.permission_accessibility),
                rationale = stringResource(R.string.permission_accessibility_rationale),
                isEnabled = isAccessibilityEnabled,
                buttonText =
                    if (isAccessibilityEnabled) {
                        stringResource(R.string.permission_enabled)
                    } else {
                        stringResource(R.string.permission_enable)
                    },
                onAction = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                actionEnabled = !isAccessibilityEnabled,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // ---- Required if you use a feature ----
            PermissionSectionHeader(
                title = stringResource(R.string.permission_section_required_if_title),
                subtitle = stringResource(R.string.permission_section_required_if_subtitle),
            )
            PermissionRow(
                label = stringResource(R.string.permission_notifications),
                rationale = stringResource(R.string.permission_notifications_rationale),
                isEnabled = isNotificationPermissionGranted,
                buttonText =
                    if (isNotificationPermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestNotificationPermission,
                actionEnabled = !isNotificationPermissionGranted,
            )

            Spacer(modifier = Modifier.height(8.dp))

            PermissionRow(
                label = stringResource(R.string.permission_notification_listener),
                rationale = stringResource(R.string.permission_notification_listener_rationale),
                isEnabled = isNotificationListenerEnabled,
                buttonText =
                    if (isNotificationListenerEnabled) {
                        stringResource(R.string.permission_enabled)
                    } else {
                        stringResource(R.string.permission_enable)
                    },
                onAction = { PermissionUtils.openNotificationListenerSettings(context) },
                actionEnabled = !isNotificationListenerEnabled,
            )

            Spacer(modifier = Modifier.height(8.dp))

            PermissionRow(
                label = stringResource(R.string.permission_camera),
                rationale = stringResource(R.string.permission_camera_rationale),
                isEnabled = isCameraPermissionGranted,
                buttonText =
                    if (isCameraPermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestCameraPermission,
                actionEnabled = !isCameraPermissionGranted,
            )

            Spacer(modifier = Modifier.height(8.dp))

            PermissionRow(
                label = stringResource(R.string.permission_location),
                rationale = stringResource(R.string.permission_location_rationale),
                isEnabled = isLocationPermissionGranted,
                buttonText =
                    if (isLocationPermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestLocationPermission,
                actionEnabled = !isLocationPermissionGranted,
            )

            // Background Location is geofence-only; rendered via a flavor seam (gms only).
            // The gms seam owns its own leading spacer so foss shows no dangling gap.
            BackgroundLocationPermissionRow()

            Spacer(modifier = Modifier.height(8.dp))

            // READ_CONTACTS and WRITE_CONTACTS, requested together in one dialog
            PermissionRow(
                label = stringResource(R.string.permission_contacts),
                rationale = stringResource(R.string.permission_contacts_rationale),
                isEnabled = isContactsPermissionGranted,
                buttonText =
                    if (isContactsPermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestContactsPermission,
                actionEnabled = !isContactsPermissionGranted,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // The five Calls permissions, requested together (a Phone dialog and a Call logs dialog)
            PermissionRow(
                label = stringResource(R.string.permission_calls),
                rationale = stringResource(R.string.permission_calls_rationale),
                isEnabled = isCallsPermissionGranted,
                buttonText =
                    if (isCallsPermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestCallsPermission,
                actionEnabled = !isCallsPermissionGranted,
            )

            Spacer(modifier = Modifier.height(8.dp))

            PermissionRow(
                label = stringResource(R.string.permission_sms),
                rationale = stringResource(R.string.permission_sms_rationale),
                isEnabled = smsGranted,
                buttonText = stringResource(if (smsGranted) R.string.permission_granted else R.string.permission_grant),
                onAction = onRequestSmsPermission,
                actionEnabled = !smsGranted,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // READ_CALENDAR and WRITE_CALENDAR, requested together in one dialog
            PermissionRow(
                label = stringResource(R.string.permission_calendar),
                rationale = stringResource(R.string.permission_calendar_rationale),
                isEnabled = isCalendarPermissionGranted,
                buttonText =
                    if (isCalendarPermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestCalendarPermission,
                actionEnabled = !isCalendarPermissionGranted,
            )

            AppListPermissionRow(viewModel, onRequestAppListPermission)

            Spacer(modifier = Modifier.height(16.dp))

            // ---- Optional ----
            PermissionSectionHeader(
                title = stringResource(R.string.permission_section_optional_title),
                subtitle = stringResource(R.string.permission_section_optional_subtitle),
            )
            PermissionRow(
                label = stringResource(R.string.permission_microphone),
                rationale = stringResource(R.string.permission_microphone_rationale),
                isEnabled = isMicrophonePermissionGranted,
                buttonText =
                    if (isMicrophonePermissionGranted) {
                        stringResource(R.string.permission_granted)
                    } else {
                        stringResource(R.string.permission_grant)
                    },
                onAction = onRequestMicrophonePermission,
                actionEnabled = !isMicrophonePermissionGranted,
            )
        }
    }
}

@Composable
internal fun PermissionRow(
    label: String,
    rationale: String,
    isEnabled: Boolean,
    buttonText: String,
    onAction: () -> Unit,
    actionEnabled: Boolean,
    spokenButtonText: String = buttonText,
) {
    val actionDescription = stringResource(R.string.permission_action_description, label, spokenButtonText)
    Layout(
        contents =
            listOf(
                {
                    // Decorative: the button says the state ("Granted", "Grant", ...), or a [spokenButtonText] does
                    Icon(
                        imageVector = if (isEnabled) Icons.Default.CheckCircle else Icons.Default.Error,
                        contentDescription = null,
                        tint = if (isEnabled) enabledColor() else disabledColor(),
                        modifier = Modifier.size(24.dp),
                    )
                },
                {
                    Column {
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = rationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                {
                    OutlinedButton(onClick = onAction, enabled = actionEnabled) {
                        // On the text: the button reads its content, and the description replaces the bare "Grant"
                        Text(
                            text = buttonText,
                            modifier = Modifier.semantics { contentDescription = actionDescription },
                        )
                    }
                },
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
    ) { (icon, text, button), constraints ->
        val gap = 8.dp.roundToPx()
        val iconPlaceable = icon.single().measure(Constraints())
        val buttonPlaceable = button.single().measure(Constraints(maxWidth = constraints.maxWidth))
        val textMeasurable = text.single()
        // Unbounded (a horizontal scroll, an intrinsic measurement): everything side by side at its natural width
        val width =
            if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                val natural = textMeasurable.maxIntrinsicWidth(Constraints.Infinity)
                maxOf(constraints.minWidth, iconPlaceable.width + gap + natural + gap + buttonPlaceable.width)
            }
        val besideWidth = width - iconPlaceable.width - gap - gap - buttonPlaceable.width
        // The text's min intrinsic width is its longest word: narrower than that, words would break
        val stacked = isPermissionButtonBelowText(besideWidth, textMeasurable.minIntrinsicWidth(Constraints.Infinity))
        val textWidth = if (stacked) width - iconPlaceable.width - gap else besideWidth
        val textPlaceable = textMeasurable.measure(Constraints(maxWidth = textWidth.coerceAtLeast(0)))
        val top = maxOf(iconPlaceable.height, textPlaceable.height, if (stacked) 0 else buttonPlaceable.height)
        val height = if (stacked) top + gap + buttonPlaceable.height else top
        // Relative: mirrored in right-to-left layouts, like a Row
        layout(width, height) {
            iconPlaceable.placeRelative(0, (top - iconPlaceable.height) / 2)
            textPlaceable.placeRelative(iconPlaceable.width + gap, (top - textPlaceable.height) / 2)
            val buttonY = if (stacked) top + gap else (top - buttonPlaceable.height) / 2
            buttonPlaceable.placeRelative(width - buttonPlaceable.width, buttonY)
        }
    }
}

/**
 * Whether a permission row's button goes below its text, aligned to the end: when the text beside it, [besideWidth]
 * wide, would be narrower than its longest word ([longestWordWidth]) and so break words, as at large fonts.
 */
internal fun isPermissionButtonBelowText(
    besideWidth: Int,
    longestWordWidth: Int,
): Boolean = besideWidth < longestWordWidth

@Composable
private fun PermissionSectionHeader(
    title: String,
    subtitle: String,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun AppListPermissionRow(
    viewModel: MainViewModel,
    onRequest: () -> Unit,
) {
    val status by viewModel.appListPermissionStatus.collectAsStateWithLifecycle()
    if (status == null || status == AppListPermissions.Status.NOT_REQUIRED) return

    val granted = status == AppListPermissions.Status.GRANTED
    Spacer(modifier = Modifier.height(8.dp))
    PermissionRow(
        label = stringResource(R.string.permission_app_list),
        rationale = stringResource(R.string.permission_app_list_rationale),
        isEnabled = granted,
        buttonText = stringResource(if (granted) R.string.permission_granted else R.string.permission_grant),
        onAction = onRequest,
        actionEnabled = !granted,
    )
}
