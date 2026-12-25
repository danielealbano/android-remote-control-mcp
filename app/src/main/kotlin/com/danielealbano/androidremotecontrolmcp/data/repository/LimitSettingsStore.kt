package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.utils.uiText

internal suspend fun DataStore<Preferences>.storeFileSizeLimit(
    limitMb: Int,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val old = prefs[FILE_SIZE_LIMIT_KEY] ?: ServerConfig.DEFAULT_FILE_SIZE_LIMIT_MB
        val wasUnlimited = prefs[FILE_SIZE_LIMIT_UNLIMITED_KEY] == true
        prefs[FILE_SIZE_LIMIT_KEY] = limitMb
        prefs[FILE_SIZE_LIMIT_UNLIMITED_KEY] = false
        if (wasUnlimited) {
            logger.submit("file_size_limit", LIMIT_UNLIMITED_LOG_VALUE, limitMb.toString()) { o, n ->
                uiText(R.string.log_limit_changed, "file_size_limit", limitLogText(o), limitLogText(n))
            }
        } else {
            logger.submit(
                "file_size_limit",
                old.toString(),
                limitMb.toString(),
                changed(R.string.log_file_size_limit_changed),
            )
        }
    }
}

internal suspend fun DataStore<Preferences>.storeFileSizeLimitUnlimited(
    unlimited: Boolean,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val mb = prefs[FILE_SIZE_LIMIT_KEY] ?: ServerConfig.DEFAULT_FILE_SIZE_LIMIT_MB
        val old = logLimitValue(if (prefs[FILE_SIZE_LIMIT_UNLIMITED_KEY] == true) null else mb)
        prefs[FILE_SIZE_LIMIT_UNLIMITED_KEY] = unlimited
        val new = logLimitValue(if (unlimited) null else mb)
        logger.submit("file_size_limit", old, new) { o, n ->
            uiText(R.string.log_limit_changed, "file_size_limit", limitLogText(o), limitLogText(n))
        }
    }
}

internal suspend fun DataStore<Preferences>.storeDownloadTimeout(
    seconds: Int,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val old = prefs[DOWNLOAD_TIMEOUT_KEY] ?: ServerConfig.DEFAULT_DOWNLOAD_TIMEOUT_SECONDS
        val wasUnlimited = prefs[DOWNLOAD_TIMEOUT_UNLIMITED_KEY] == true
        prefs[DOWNLOAD_TIMEOUT_KEY] = seconds
        prefs[DOWNLOAD_TIMEOUT_UNLIMITED_KEY] = false
        if (wasUnlimited) {
            logger.submit("download_timeout", LIMIT_UNLIMITED_LOG_VALUE, seconds.toString()) { o, n ->
                uiText(R.string.log_limit_changed, "download_timeout", limitLogText(o), limitLogText(n))
            }
        } else {
            logger.submit(
                "download_timeout",
                old.toString(),
                seconds.toString(),
                changed(R.string.log_download_timeout_changed),
            )
        }
    }
}

internal suspend fun DataStore<Preferences>.storeDownloadTimeoutUnlimited(
    unlimited: Boolean,
    logger: SettingsChangeLogger,
) {
    edit { prefs ->
        val seconds = prefs[DOWNLOAD_TIMEOUT_KEY] ?: ServerConfig.DEFAULT_DOWNLOAD_TIMEOUT_SECONDS
        val old = logLimitValue(if (prefs[DOWNLOAD_TIMEOUT_UNLIMITED_KEY] == true) null else seconds)
        prefs[DOWNLOAD_TIMEOUT_UNLIMITED_KEY] = unlimited
        val new = logLimitValue(if (unlimited) null else seconds)
        logger.submit("download_timeout", old, new) { o, n ->
            uiText(R.string.log_limit_changed, "download_timeout", limitLogText(o), limitLogText(n))
        }
    }
}
