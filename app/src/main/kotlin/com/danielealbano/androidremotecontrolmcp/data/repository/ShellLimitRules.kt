package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.preferences.core.MutablePreferences
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.SHELL_OUTPUT_CROSS_LIMITS
import com.danielealbano.androidremotecontrolmcp.data.model.ShellConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ShellLimit
import com.danielealbano.androidremotecontrolmcp.utils.uiText

private const val KIB_PER_MIB = 1024L

/**
 * What is wrong with setting [limit] to [value] (null = unlimited) in [current], or null when the result is a valid
 * configuration.
 */
internal fun crossLimitError(
    current: ShellConfig,
    limit: ShellLimit,
    value: Int?,
): String? {
    val next = current.withLimit(limit, value)
    return backgroundTimeoutError(limit, next, value) ?: memoryCapError(limit, next)
}

private fun memoryCapError(
    limit: ShellLimit,
    next: ShellConfig,
): String? {
    val cap = next.limit(ShellLimit.OUTPUT_MEMORY_CAP_MIB)
    val memory = next.outputMemoryKib()
    val overCap = cap != null && memory != null && memory > cap * KIB_PER_MIB
    return if (limit in SHELL_OUTPUT_CROSS_LIMITS && overCap) {
        "Running plus kept processes times the output kept per process must not exceed $cap MiB"
    } else {
        null
    }
}

private fun backgroundTimeoutError(
    limit: ShellLimit,
    next: ShellConfig,
    value: Int?,
): String? =
    when (limit) {
        ShellLimit.BACKGROUND_TIMEOUT_DEFAULT_MINUTES -> {
            val max = next.limit(ShellLimit.BACKGROUND_TIMEOUT_MAX_MINUTES)
            val overMax = max != null && (value == null || value > max)
            if (overMax) "Must not exceed the maximum background timeout ($max)" else null
        }

        ShellLimit.BACKGROUND_TIMEOUT_MAX_MINUTES -> {
            val default = next.limit(ShellLimit.BACKGROUND_TIMEOUT_DEFAULT_MINUTES)
            when {
                default == null && value != null -> {
                    "Must not be below the default background timeout"
                }

                default != null && value != null && value < default -> {
                    "Must not be below the default background timeout ($default)"
                }

                else -> {
                    null
                }
            }
        }

        else -> {
            null
        }
    }

internal fun applyShellLimit(
    prefs: MutablePreferences,
    limit: ShellLimit,
    value: Int,
    logger: SettingsChangeLogger,
): Result<Int> {
    val current = mapShellConfig(prefs)
    val error = crossLimitError(current, limit, value)
    if (error != null) return Result.failure(IllegalArgumentException(error))
    val old = logValue(current.limit(limit))
    prefs[shellLimitKey(limit)] = value
    prefs[shellLimitUnlimitedKey(limit)] = false
    submitShellLimitChange(limit, old, logValue(value), logger)
    return Result.success(value)
}

internal fun applyShellLimitUnlimited(
    prefs: MutablePreferences,
    limit: ShellLimit,
    unlimited: Boolean,
    logger: SettingsChangeLogger,
): Result<Unit> {
    val current = mapShellConfig(prefs)
    val value =
        if (unlimited) {
            null
        } else {
            current.limits[limit]?.takeIf(limit::isValid) ?: limit.defaultValue
        }
    val error = crossLimitError(current, limit, value)
    if (error != null) return Result.failure(IllegalArgumentException(error))
    val old = logValue(current.limit(limit))
    prefs[shellLimitUnlimitedKey(limit)] = unlimited
    submitShellLimitChange(limit, old, logValue(current.withLimit(limit, value).limit(limit)), logger)
    return Result.success(Unit)
}

private fun submitShellLimitChange(
    limit: ShellLimit,
    old: String,
    new: String,
    logger: SettingsChangeLogger,
) {
    logger.submit(limit.key, old, new) { o, n ->
        uiText(R.string.log_shell_setting_changed, limit.key, logText(o), logText(n))
    }
}
