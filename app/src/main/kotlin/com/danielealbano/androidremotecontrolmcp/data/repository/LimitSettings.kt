package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.LIMIT_OUT_OF_RANGE
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting
import com.danielealbano.androidremotecontrolmcp.utils.uiText

/** The value logged in place of a number when a limit is unlimited; rendered as the Unlimited string. */
internal const val LIMIT_UNLIMITED_LOG_VALUE = "unlimited"

internal fun limitValueKey(limit: Limit): Preferences.Key<Int> = intPreferencesKey(limit.key)

internal fun limitUnlimitedKey(limit: Limit): Preferences.Key<Boolean> = booleanPreferencesKey(limit.unlimitedKey)

internal fun logLimitValue(value: Int?): String = value?.toString() ?: LIMIT_UNLIMITED_LOG_VALUE

internal fun limitLogText(value: String): Any {
    val unlimited = value == LIMIT_UNLIMITED_LOG_VALUE
    return if (unlimited) uiText(R.string.limit_unlimited) else value
}

/** The [Limit] values and unlimited switches saved in [prefs]. */
internal fun readLimitsConfig(prefs: Preferences): LimitsConfig =
    LimitsConfig(
        values =
            Limit.entries
                .mapNotNull { limit -> prefs[limitValueKey(limit)]?.takeIf(limit::isValid)?.let { limit to it } }
                .toMap(),
        unlimited = Limit.entries.filter { prefs[limitUnlimitedKey(it)] == true }.toSet(),
    )

internal fun validatedLimit(
    limit: Limit,
    value: Int,
): Result<Int> =
    if (limit.isValid(value)) {
        Result.success(value)
    } else {
        invalidSetting(LIMIT_OUT_OF_RANGE, "Must be at least ${limit.min}", limit.min)
    }

internal suspend fun DataStore<Preferences>.updateLimitSetting(
    limit: Limit,
    value: Int,
    logger: SettingsChangeLogger,
): Result<Int> {
    val valid = validatedLimit(limit, value)
    if (valid.isFailure) return valid
    storeLimit(limit, value, logger)
    return Result.success(value)
}

internal suspend fun DataStore<Preferences>.storeLimit(
    limit: Limit,
    value: Int,
    logger: SettingsChangeLogger,
) {
    val valid = validatedLimit(limit, value).getOrThrow()
    edit { prefs ->
        val old = logLimitValue(readLimitsConfig(prefs).limit(limit))
        prefs[limitValueKey(limit)] = valid
        prefs[limitUnlimitedKey(limit)] = false
        logger.submit(limit.key, old, valid.toString()) { o, n ->
            uiText(R.string.log_limit_changed, limit.key, limitLogText(o), limitLogText(n))
        }
    }
}

internal suspend fun DataStore<Preferences>.storeLimitUnlimited(
    limit: Limit,
    unlimited: Boolean,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val old = logLimitValue(readLimitsConfig(prefs).limit(limit))
        prefs[limitUnlimitedKey(limit)] = unlimited
        val new = logLimitValue(readLimitsConfig(prefs).limit(limit))
        logger.submit(limit.key, old, new) { o, n ->
            uiText(R.string.log_limit_changed, limit.key, limitLogText(o), limitLogText(n))
        }
    }
}
