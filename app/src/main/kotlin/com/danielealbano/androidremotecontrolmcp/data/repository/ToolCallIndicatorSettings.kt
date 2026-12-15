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

internal val TOOL_CALL_INDICATOR_ENABLED_KEY = booleanPreferencesKey("tool_call_indicator_enabled")
internal val TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY = intPreferencesKey("tool_call_indicator_wait_seconds")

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
        prefs[TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY] = validWait
        logger.submit(
            TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY.name,
            old.toString(),
            validWait.toString(),
            changed(R.string.log_tool_call_indicator_wait_changed),
        )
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
