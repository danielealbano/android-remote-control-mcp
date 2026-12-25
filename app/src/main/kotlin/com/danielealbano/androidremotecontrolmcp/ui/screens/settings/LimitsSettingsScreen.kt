@file:Suppress("FunctionNaming")

package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarBackButton
import com.danielealbano.androidremotecontrolmcp.ui.components.TopBarTitle
import com.danielealbano.androidremotecontrolmcp.ui.components.UnlimitedSwitchRow
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.LimitField
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.LimitInputError
import com.danielealbano.androidremotecontrolmcp.ui.viewmodels.LimitsSettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LimitsSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LimitsSettingsViewModel = hiltViewModel(),
) {
    val fields by viewModel.limitFields.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { TopBarTitle(stringResource(R.string.settings_limits_title)) },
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
            Text(
                text = stringResource(R.string.limits_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Limit.entries.forEach { limit ->
                val field = fields[limit] ?: return@forEach
                Spacer(Modifier.height(8.dp))
                LimitRow(
                    limit = limit,
                    field = field,
                    onChange = viewModel::updateLimit,
                    onChangeUnlimited = viewModel::updateLimitUnlimited,
                )
            }
        }
    }
}

@Composable
private fun LimitRow(
    limit: Limit,
    field: LimitField,
    onChange: (Limit, String) -> Unit,
    onChangeUnlimited: (Limit, Boolean) -> Unit,
) {
    OutlinedTextField(
        value = field.text,
        onValueChange = { onChange(limit, it) },
        label = { Text(stringResource(limitLabel(limit))) },
        isError = field.error != null,
        supportingText = field.error?.let { error -> { Text(limitErrorText(limit, error)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        enabled = !field.unlimited,
        modifier = Modifier.fillMaxWidth(),
    )
    UnlimitedSwitchRow(
        checked = field.unlimited,
        onCheckedChange = { onChangeUnlimited(limit, it) },
    )
}

@Suppress("CyclomaticComplexMethod")
@StringRes
private fun limitLabel(limit: Limit): Int =
    when (limit) {
        Limit.PAGE_SIZE -> R.string.limit_label_page_size
        Limit.CALENDAR_SEARCH_WINDOW_DAYS -> R.string.limit_label_calendar_search_window_days
        Limit.SMS_BODY_CHARS -> R.string.limit_label_sms_body_chars
        Limit.SMS_WAIT_SECONDS -> R.string.limit_label_sms_wait_seconds
        Limit.NOTIFICATION_SNOOZE_DAYS -> R.string.limit_label_notification_snooze_days
        Limit.NOTIFICATION_REPLY_CHARS -> R.string.limit_label_notification_reply_chars
        Limit.TEXT_INPUT_CHARS -> R.string.limit_label_text_input_chars
        Limit.TEXT_SEARCH_CHARS -> R.string.limit_label_text_search_chars
        Limit.TYPING_SPEED_MS -> R.string.limit_label_typing_speed_ms
        Limit.GESTURE_DURATION_SECONDS -> R.string.limit_label_gesture_duration_seconds
        Limit.GESTURE_PATHS -> R.string.limit_label_gesture_paths
        Limit.GESTURE_POINTS_PER_PATH -> R.string.limit_label_gesture_points_per_path
        Limit.SCROLL_VARIANCE_PERCENT -> R.string.limit_label_scroll_variance_percent
        Limit.SCROLL_TO_NODE_ATTEMPTS -> R.string.limit_label_scroll_to_node_attempts
        Limit.WAIT_TIMEOUT_SECONDS -> R.string.limit_label_wait_timeout_seconds
        Limit.NODE_SCREENSHOT_IDS -> R.string.limit_label_node_screenshot_ids
        Limit.SCREENSHOT_PIXELS -> R.string.limit_label_screenshot_pixels
        Limit.CAMERA_VIDEO_SECONDS -> R.string.limit_label_camera_video_seconds
        Limit.CAMERA_INLINE_WIDTH -> R.string.limit_label_camera_inline_width
        Limit.CAMERA_INLINE_HEIGHT -> R.string.limit_label_camera_inline_height
        Limit.SHELL_SCRIPT_BYTES -> R.string.limit_label_shell_script_bytes
        Limit.SHELL_JUSTIFICATION_CHARS -> R.string.limit_label_shell_justification_chars
        Limit.SHARE_LINK_COUNT -> R.string.limit_label_share_link_count
        Limit.SHARE_LINK_TOTAL_MB -> R.string.limit_label_share_link_total_mb
        Limit.SHARE_LINK_TTL_MINUTES -> R.string.limit_label_share_link_ttl_minutes
        Limit.SHARED_INBOX_ITEMS -> R.string.limit_label_shared_inbox_items
        Limit.SHARED_INBOX_TOTAL_MB -> R.string.limit_label_shared_inbox_total_mb
        Limit.SHARED_INBOX_FILE_MB -> R.string.limit_label_shared_inbox_file_mb
        Limit.SHARED_INBOX_TTL_MINUTES -> R.string.limit_label_shared_inbox_ttl_minutes
        Limit.LOCATION_FRESH_FIX_SECONDS -> R.string.limit_label_location_fresh_fix_seconds
    }

@Composable
private fun limitErrorText(
    limit: Limit,
    error: LimitInputError,
): String =
    when (error) {
        LimitInputError.REQUIRED -> stringResource(R.string.shell_limit_error_required)
        LimitInputError.NOT_A_NUMBER -> stringResource(R.string.shell_limit_error_not_a_number)
        LimitInputError.OUT_OF_RANGE -> stringResource(R.string.limit_error_out_of_range, limit.min)
    }
