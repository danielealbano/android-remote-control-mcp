package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.danielealbano.androidremotecontrolmcp.R

internal val AUTO_START_ON_APP_OPEN_KEY = booleanPreferencesKey("auto_start_on_app_open")

internal suspend fun DataStore<Preferences>.storeAutoStartOnAppOpen(
    enabled: Boolean,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val old = prefs[AUTO_START_ON_APP_OPEN_KEY] ?: false
        prefs[AUTO_START_ON_APP_OPEN_KEY] = enabled
        logger.submitToggle(
            AUTO_START_ON_APP_OPEN_KEY.name,
            old,
            enabled,
            R.string.log_subject_auto_start_on_app_open,
        )
    }
}
