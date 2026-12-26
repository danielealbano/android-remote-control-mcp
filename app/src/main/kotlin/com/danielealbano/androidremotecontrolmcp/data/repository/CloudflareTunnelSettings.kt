package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode

internal fun readCloudflareTunnelMode(name: String?): CloudflareTunnelMode =
    CloudflareTunnelMode.entries.firstOrNull { it.name == name } ?: CloudflareTunnelMode.FREE

internal val CLOUDFLARE_TUNNEL_EXTRA_ARGS_KEY = stringPreferencesKey("cloudflare_tunnel_extra_args")
internal val CLOUDFLARE_TUNNEL_RUN_ARGS_KEY = stringPreferencesKey("cloudflare_tunnel_run_args")

internal suspend fun DataStore<Preferences>.storeCloudflareExtraArgs(
    logger: SettingsChangeLogger,
    extraArgs: String,
) = storeCloudflareArgs(
    logger,
    CLOUDFLARE_TUNNEL_EXTRA_ARGS_KEY,
    extraArgs,
    R.string.log_cloudflare_tunnel_extra_args_changed,
)

internal suspend fun DataStore<Preferences>.storeCloudflareRunArgs(
    logger: SettingsChangeLogger,
    runArgs: String,
) = storeCloudflareArgs(
    logger,
    CLOUDFLARE_TUNNEL_RUN_ARGS_KEY,
    runArgs,
    R.string.log_cloudflare_tunnel_run_args_changed,
)

private suspend fun DataStore<Preferences>.storeCloudflareArgs(
    logger: SettingsChangeLogger,
    key: Preferences.Key<String>,
    value: String,
    @StringRes messageRes: Int,
) {
    edit { prefs ->
        val old = prefs[key] ?: ""
        prefs[key] = value
        logger.submit(key.name, old, value, changed(messageRes))
    }
}
