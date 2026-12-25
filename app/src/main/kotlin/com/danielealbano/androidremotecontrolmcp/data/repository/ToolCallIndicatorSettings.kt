package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.TOOL_CALL_INDICATOR_WAIT_OUT_OF_RANGE
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting
import com.danielealbano.androidremotecontrolmcp.utils.uiText

internal val TOOL_CALL_INDICATOR_ENABLED_KEY = booleanPreferencesKey("tool_call_indicator_enabled")
internal val TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY = intPreferencesKey("tool_call_indicator_wait_seconds")
internal val TOOL_CALL_INDICATOR_WAIT_UNLIMITED_KEY = booleanPreferencesKey("tool_call_indicator_wait_unlimited")

internal suspend fun DataStore<Preferences>.storeToolCallIndicatorEnabled(
    enabled: Boolean,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val old = prefs[TOOL_CALL_INDICATOR_ENABLED_KEY] ?: true
        prefs[TOOL_CALL_INDICATOR_ENABLED_KEY] = enabled
        logger.submitToggle("tool_call_indicator", old, enabled, R.string.log_subject_tool_call_indicator)
    }
}

internal suspend fun DataStore<Preferences>.storeIndicatorWait(
    seconds: Int,
    logger: SettingsChangeLogger,
) {
    val validWait = validatedIndicatorWait(seconds).getOrThrow()
    edit { prefs ->
        val old = prefs[TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY] ?: ServerConfig.DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS
        val wasUnlimited = prefs[TOOL_CALL_INDICATOR_WAIT_UNLIMITED_KEY] == true
        prefs[TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY] = validWait
        prefs[TOOL_CALL_INDICATOR_WAIT_UNLIMITED_KEY] = false
        if (wasUnlimited) {
            logger.submit(
                TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY.name,
                LIMIT_UNLIMITED_LOG_VALUE,
                validWait.toString(),
            ) { o, n ->
                uiText(R.string.log_limit_changed, "tool_call_indicator_wait", limitLogText(o), limitLogText(n))
            }
        } else {
            logger.submit(
                TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY.name,
                old.toString(),
                validWait.toString(),
                changed(R.string.log_tool_call_indicator_wait_changed),
            )
        }
    }
}

internal suspend fun DataStore<Preferences>.storeIndicatorWaitUnlimited(
    unlimited: Boolean,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val seconds =
            prefs[TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY] ?: ServerConfig.DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS
        val old = logLimitValue(if (prefs[TOOL_CALL_INDICATOR_WAIT_UNLIMITED_KEY] == true) null else seconds)
        prefs[TOOL_CALL_INDICATOR_WAIT_UNLIMITED_KEY] = unlimited
        val new = logLimitValue(if (unlimited) null else seconds)
        logger.submit("tool_call_indicator_wait", old, new) { o, n ->
            uiText(R.string.log_limit_changed, "tool_call_indicator_wait", limitLogText(o), limitLogText(n))
        }
    }
}

internal fun validatedIndicatorWait(seconds: Int): Result<Int> {
    val min = ServerConfig.MIN_TOOL_CALL_INDICATOR_WAIT_SECONDS
    val max = ServerConfig.MAX_TOOL_CALL_INDICATOR_WAIT_SECONDS
    return if (seconds in min..max) {
        Result.success(seconds)
    } else {
        invalidSetting(
            TOOL_CALL_INDICATOR_WAIT_OUT_OF_RANGE,
            "Tool-call indicator wait must be between $min and $max seconds",
            min,
            max,
        )
    }
}
