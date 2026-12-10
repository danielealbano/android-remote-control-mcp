package com.danielealbano.androidremotecontrolmcp.ui.components

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.InvalidSettingException
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem

/**
 * Text for the user that a view model holds without a [android.content.Context]: a string resource and its format
 * arguments, resolved in the user's language when shown.
 *
 * @property resId The string resource.
 * @property args The format arguments of [resId], in order.
 */
data class UiText(
    @StringRes val resId: Int,
    val args: List<Any> = emptyList(),
) {
    /** This text in the user's language. */
    @Composable
    fun resolve(): String = stringResource(resId, *args.toTypedArray())

    /** This text in the language of [resources]. */
    fun resolve(resources: Resources): String = resources.getString(resId, *args.toTypedArray())
}

/** This problem as text for the user, in their language. */
fun SettingProblem.toUiText(): UiText = UiText(SETTING_PROBLEM_TEXT.getValue(reason), args)

/**
 * The text for the user of a failed validation: the [SettingProblem] of an [InvalidSettingException], or the
 * English message of any other failure, shown as is.
 */
fun Throwable.toSettingErrorText(): UiText =
    (this as? InvalidSettingException)?.problem?.toUiText()
        ?: UiText(R.string.setting_error_untranslated, listOf(message ?: javaClass.simpleName))

/** The text of each [SettingProblem.Reason], whose format arguments are the problem's args. */
internal val SETTING_PROBLEM_TEXT: Map<SettingProblem.Reason, Int> =
    mapOf(
        SettingProblem.Reason.PORT_OUT_OF_RANGE to R.string.port_error_out_of_range,
        SettingProblem.Reason.CERTIFICATE_HOSTNAME_EMPTY to R.string.certificate_hostname_error_empty,
        SettingProblem.Reason.CERTIFICATE_HOSTNAME_INVALID to R.string.certificate_hostname_error_invalid,
        SettingProblem.Reason.FILE_SIZE_LIMIT_OUT_OF_RANGE to R.string.storage_file_size_limit_error,
        SettingProblem.Reason.DOWNLOAD_TIMEOUT_OUT_OF_RANGE to R.string.storage_download_timeout_error,
        SettingProblem.Reason.DEVICE_SLUG_TOO_LONG to R.string.device_slug_error_too_long,
        SettingProblem.Reason.DEVICE_SLUG_INVALID to R.string.device_slug_error_invalid,
        SettingProblem.Reason.ENDPOINT_URL_EMPTY to R.string.channel_endpoint_url_error_empty,
        SettingProblem.Reason.URL_NOT_HTTP to R.string.url_error_not_http,
        SettingProblem.Reason.URL_INVALID to R.string.url_error_invalid,
        SettingProblem.Reason.BIND_ADDRESS_EMPTY to R.string.bind_address_error_empty,
        SettingProblem.Reason.BIND_ADDRESS_NOT_IP to R.string.bind_address_error_not_ip,
        SettingProblem.Reason.BIND_ADDRESS_LINK_LOCAL to R.string.bind_address_error_link_local,
        SettingProblem.Reason.BIND_ADDRESS_ZONE_INDEX to R.string.bind_address_error_zone_index,
        SettingProblem.Reason.BIND_ADDRESS_NOT_ON_DEVICE to R.string.bind_address_error_not_on_device,
        SettingProblem.Reason.TUNNEL_PORT_NEEDS_OWN_LISTENER to R.string.tunnel_port_error_needs_own_listener,
    )
