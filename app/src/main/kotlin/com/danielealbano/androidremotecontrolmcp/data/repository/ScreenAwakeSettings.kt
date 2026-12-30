package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.SCREEN_AWAKE_TIMEOUT_OUT_OF_RANGE
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting

private val SCREEN_AWAKE_TIMEOUT_KEY = intPreferencesKey("screen_awake_timeout_seconds")

internal fun Preferences.screenAwakeTimeout(): Int =
    runCatching { this[SCREEN_AWAKE_TIMEOUT_KEY] }
        .getOrNull()
        ?.takeIf(ServerConfig::isValidScreenAwakeTimeout)
        ?: ServerConfig.DEFAULT_SCREEN_AWAKE_TIMEOUT_SECONDS

internal suspend fun DataStore<Preferences>.saveGrace(
    seconds: Int,
    logger: SettingsChangeLogger,
) {
    val timeout = validatedScreenAwakeTimeout(seconds).getOrThrow()
    edit { prefs ->
        val old = prefs.screenAwakeTimeout()
        prefs[SCREEN_AWAKE_TIMEOUT_KEY] = timeout
        logger.submit(
            SCREEN_AWAKE_TIMEOUT_KEY.name,
            old.toString(),
            timeout.toString(),
            changed(R.string.log_screen_awake_timeout_changed),
        )
    }
}

internal fun validatedScreenAwakeTimeout(seconds: Int): Result<Int> =
    if (ServerConfig.isValidScreenAwakeTimeout(seconds)) {
        Result.success(seconds)
    } else {
        invalidSetting(
            SCREEN_AWAKE_TIMEOUT_OUT_OF_RANGE,
            "Screen-awake timeout must be 0 (disabled) or between " +
                "${ServerConfig.MIN_SCREEN_AWAKE_TIMEOUT_SECONDS} and " +
                "${ServerConfig.MAX_SCREEN_AWAKE_TIMEOUT_SECONDS} seconds",
            ServerConfig.DEFAULT_SCREEN_AWAKE_TIMEOUT_SECONDS,
            ServerConfig.MIN_SCREEN_AWAKE_TIMEOUT_SECONDS,
            ServerConfig.MAX_SCREEN_AWAKE_TIMEOUT_SECONDS,
        )
    }

interface ScreenAwakeSettings {
    /** Persists a validated screen-awake idle grace; zero disables it. */
    suspend fun updateScreenAwakeTimeout(seconds: Int)

    /** Validates zero (disabled) or the configured nonzero screen-awake timeout range. */
    fun validateScreenAwakeTimeout(seconds: Int): Result<Int>
}

internal class ScreenAwakeSettingsImpl(
    private val dataStore: DataStore<Preferences>,
    private val settingsChangeLogger: SettingsChangeLogger,
) : ScreenAwakeSettings {
    override suspend fun updateScreenAwakeTimeout(seconds: Int) = dataStore.saveGrace(seconds, settingsChangeLogger)

    override fun validateScreenAwakeTimeout(seconds: Int): Result<Int> = validatedScreenAwakeTimeout(seconds)
}
