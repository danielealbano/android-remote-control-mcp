package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.utils.autoStopText
import com.danielealbano.androidremotecontrolmcp.utils.uiText

internal val AUTO_STOP_MINUTES_KEY = intPreferencesKey("auto_stop_after_inactivity_minutes")

internal suspend fun DataStore<Preferences>.storeAutoStopMinutes(
    minutes: Int,
    logger: SettingsChangeLogger,
) {
    val validMinutes = validatedAutoStop(minutes).getOrThrow()
    edit { prefs ->
        val old = prefs[AUTO_STOP_MINUTES_KEY] ?: ServerConfig.AUTO_STOP_OFF
        prefs[AUTO_STOP_MINUTES_KEY] = validMinutes
        logger.submit(AUTO_STOP_MINUTES_KEY.name, old.toString(), validMinutes.toString()) { o, n ->
            uiText(R.string.log_auto_stop_changed, autoStopText(o.toInt()), autoStopText(n.toInt()))
        }
    }
}

/** Any number of minutes, 0 meaning never; only adb can send a refused one, so its message is for logcat alone. */
internal fun validatedAutoStop(minutes: Int): Result<Int> =
    if (minutes >= ServerConfig.AUTO_STOP_OFF) {
        Result.success(minutes)
    } else {
        Result.failure(IllegalArgumentException("The auto-stop minutes must be 0 (off) or more"))
    }
