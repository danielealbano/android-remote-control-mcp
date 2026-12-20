package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.danielealbano.androidremotecontrolmcp.R
import javax.inject.Inject

internal val ALLOW_HTTP_DOWNLOADS_KEY = booleanPreferencesKey("allow_http_downloads")
internal val ALLOW_UNVERIFIED_HTTPS_KEY = booleanPreferencesKey("allow_unverified_https_certs")
internal val BLOCK_LOCAL_NETWORK_DOWNLOADS_KEY = booleanPreferencesKey("block_local_network_downloads")

/**
 * [DownloadSettings] backed by the same Preferences DataStore as [SettingsRepositoryImpl] (which delegates these
 * members here); changes are coalesced-logged through [SettingsChangeLogger].
 */
class DownloadSettingsImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val settingsChangeLogger: SettingsChangeLogger,
    ) : DownloadSettings {
        override suspend fun updateAllowHttpDownloads(enabled: Boolean) =
            updateToggle(
                ALLOW_HTTP_DOWNLOADS_KEY,
                enabled,
                R.string.log_subject_http_downloads,
                R.string.log_setting_allowed,
                R.string.log_setting_disallowed,
            )

        override suspend fun updateAllowUnverifiedHttpsCerts(enabled: Boolean) =
            updateToggle(
                ALLOW_UNVERIFIED_HTTPS_KEY,
                enabled,
                R.string.log_subject_unverified_https,
                R.string.log_setting_allowed,
                R.string.log_setting_disallowed,
            )

        override suspend fun updateBlockLocalNetworkDownloads(enabled: Boolean) =
            updateToggle(
                BLOCK_LOCAL_NETWORK_DOWNLOADS_KEY,
                enabled,
                R.string.log_subject_local_network_downloads,
                R.string.log_setting_blocked,
                R.string.log_setting_allowed,
            )

        /** Stores [enabled] under [key] (all download switches default to off) and logs the change. */
        private suspend fun updateToggle(
            key: Preferences.Key<Boolean>,
            enabled: Boolean,
            @StringRes subject: Int,
            @StringRes onText: Int,
            @StringRes offText: Int,
        ) {
            dataStore.edit { prefs ->
                val old = prefs[key] ?: false
                prefs[key] = enabled
                settingsChangeLogger.submitToggle(key.name, old, enabled, subject, onText, offText)
            }
        }
    }
