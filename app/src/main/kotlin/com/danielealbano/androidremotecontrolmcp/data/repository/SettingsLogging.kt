package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.danielealbano.androidremotecontrolmcp.utils.UiText

/** Reads the previous scalar value, persists [newValue], and submits a coalesced change entry. */
internal suspend fun <T : Any> DataStore<Preferences>.logScalarChange(
    key: Preferences.Key<T>,
    coalesceKey: String,
    newValue: T,
    default: T,
    logger: SettingsChangeLogger,
    render: (old: String, new: String) -> UiText,
) {
    edit { prefs ->
        val old = prefs[key] ?: default
        prefs[key] = newValue
        logger.submit(coalesceKey, old.toString(), newValue.toString(), render)
    }
}

/** Persists a secret setting and logs [text], which never shows its values. */
internal suspend fun DataStore<Preferences>.logSecretChange(
    key: Preferences.Key<String>,
    coalesceKey: String,
    newValue: String,
    logger: SettingsChangeLogger,
    @StringRes text: Int,
) = logScalarChange(key, coalesceKey, newValue, "", logger, changedSecret(text))

internal fun SettingsChangeLogger.logToggle(
    key: String,
    oldValue: Boolean,
    newValue: Boolean,
    @StringRes subject: Int,
) {
    submitToggle(key, oldValue, newValue, subject)
}
