package com.danielealbano.androidremotecontrolmcp.data.model

/**
 * Why a setting value was refused. [message] is the English text that adb, the logs, the server and the AI agent
 * read; the screens show [reason] with [args] in the user's language.
 *
 * @property reason What is wrong with the value.
 * @property message The English description of the problem.
 * @property args The values the translated text names, in the order the reason's text uses them.
 */
data class SettingProblem(
    val reason: Reason,
    val message: String,
    val args: List<Any> = emptyList(),
) {
    /** What is wrong with a setting value. */
    enum class Reason {
        PORT_OUT_OF_RANGE,
        CERTIFICATE_HOSTNAME_EMPTY,
        CERTIFICATE_HOSTNAME_INVALID,
        FILE_SIZE_LIMIT_OUT_OF_RANGE,
        DOWNLOAD_TIMEOUT_OUT_OF_RANGE,
        SCREEN_AWAKE_TIMEOUT_OUT_OF_RANGE,
        TOOL_CALL_INDICATOR_WAIT_OUT_OF_RANGE,
        DEVICE_SLUG_TOO_LONG,
        DEVICE_SLUG_INVALID,
        ENDPOINT_URL_EMPTY,
        URL_NOT_HTTP,
        URL_INVALID,
        BIND_ADDRESS_EMPTY,
        BIND_ADDRESS_NOT_IP,
        BIND_ADDRESS_LINK_LOCAL,
        BIND_ADDRESS_ZONE_INDEX,
        BIND_ADDRESS_NOT_ON_DEVICE,
        TUNNEL_PORT_NEEDS_OWN_LISTENER,
    }
}

/** A setting value that validation refused because of [problem]; its message is the problem's English text. */
class InvalidSettingException(
    val problem: SettingProblem,
) : IllegalArgumentException(problem.message)

/** A failed validation result: an [InvalidSettingException] whose problem has [reason], [message] and [args]. */
fun <T> invalidSetting(
    reason: SettingProblem.Reason,
    message: String,
    vararg args: Any,
): Result<T> = Result.failure(InvalidSettingException(SettingProblem(reason, message, args.toList())))
