package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.EventChannelConfig
import com.danielealbano.androidremotecontrolmcp.data.model.NotificationFilterMode
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting
import com.danielealbano.androidremotecontrolmcp.utils.pluralText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URL
import java.util.UUID
import javax.inject.Inject

/**
 * [EventChannelSettings] backed by the same Preferences DataStore as [SettingsRepositoryImpl] (which
 * delegates these members here). Every mutation is coalesced-logged through [SettingsChangeLogger];
 * secrets (auth token) log as "changed" with no value, and set-valued settings are compared
 * losslessly so a count-preserving membership swap is never dropped as a no-op.
 */
@Suppress("TooManyFunctions")
class EventChannelSettingsImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val settingsChangeLogger: SettingsChangeLogger,
    ) : EventChannelSettings {
        override val eventChannelConfig: Flow<EventChannelConfig> =
            dataStore.data.map { prefs ->
                val json = prefs[EVENT_CHANNEL_CONFIG_KEY] ?: return@map EventChannelConfig()
                EventChannelConfig.fromJsonOrDefault(json)
            }

        override suspend fun getEventChannelConfig(): EventChannelConfig = eventChannelConfig.first()

        private suspend fun updateConfig(
            transform: (EventChannelConfig) -> EventChannelConfig,
        ): Pair<EventChannelConfig, EventChannelConfig> {
            val current = getEventChannelConfig()
            val updated = transform(current)
            dataStore.edit { prefs -> prefs[EVENT_CHANNEL_CONFIG_KEY] = updated.toJson() }
            return current to updated
        }

        private fun logToggle(
            key: String,
            oldValue: Boolean,
            newValue: Boolean,
            @StringRes subject: Int,
        ) {
            settingsChangeLogger.submitToggle(key, oldValue, newValue, subject)
        }

        override suspend fun updateEventChannelEnabled(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(enabled = enabled) }
            logToggle("channel_enabled", old.enabled, new.enabled, R.string.log_subject_event_channel)
        }

        override suspend fun updateEventChannelEndpointUrl(url: String) {
            val (old, new) = updateConfig { it.copy(endpointUrl = url) }
            settingsChangeLogger.submit("channel_endpoint", old.endpointUrl, new.endpointUrl) { o, n ->
                uiText(R.string.log_channel_endpoint_changed, o, n)
            }
        }

        override suspend fun updateEventChannelAuthToken(token: String) {
            val (old, new) = updateConfig { it.copy(authToken = token) }
            val render = changedSecret(R.string.log_channel_auth_token_changed)
            settingsChangeLogger.submit("channel_auth_token", old.authToken, new.authToken, render)
        }

        override suspend fun generateNewEventChannelAuthToken(): String {
            val token = UUID.randomUUID().toString()
            updateEventChannelAuthToken(token)
            return token
        }

        override fun validateEndpointUrl(url: String): Result<String> {
            if (url.isBlank()) {
                return invalidSetting(SettingProblem.Reason.ENDPOINT_URL_EMPTY, "Endpoint URL cannot be empty")
            }
            return try {
                val parsed = URL(url)
                if (parsed.protocol != "http" && parsed.protocol != "https") {
                    invalidSetting(SettingProblem.Reason.URL_NOT_HTTP, "URL must use http or https protocol")
                } else {
                    Result.success(url)
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                val detail = "${e.message}"
                invalidSetting(SettingProblem.Reason.URL_INVALID, "Invalid URL format: $detail", detail)
            }
        }

        override suspend fun updateNotificationChannelEnabled(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(notifications = it.notifications.copy(enabled = enabled)) }
            logToggle(
                "channel_notifications",
                old.notifications.enabled,
                new.notifications.enabled,
                R.string.log_subject_notification_events,
            )
        }

        override suspend fun updateNotificationFilterMode(mode: NotificationFilterMode) {
            val (old, new) = updateConfig { it.copy(notifications = it.notifications.copy(filterMode = mode)) }
            settingsChangeLogger.submit(
                "channel_notif_filter_mode",
                old.notifications.filterMode.name,
                new.notifications.filterMode.name,
            ) { o, n -> uiText(R.string.log_notification_filter_mode_changed, o, n) }
        }

        override suspend fun updateNotificationFilterApps(apps: Set<String>) {
            val (old, new) = updateConfig { it.copy(notifications = it.notifications.copy(filterApps = apps)) }
            logSetChange(
                "channel_notif_filter_apps",
                old.notifications.filterApps,
                new.notifications.filterApps,
                R.string.log_notification_filter_apps_changed,
                R.plurals.log_count_apps,
            )
        }

        override suspend fun updateWifiChannelEnabled(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(wifi = it.wifi.copy(enabled = enabled)) }
            logToggle("channel_wifi", old.wifi.enabled, new.wifi.enabled, R.string.log_subject_wifi_events)
        }

        override suspend fun updateWifiSsids(ssids: Set<String>) {
            val (old, new) = updateConfig { it.copy(wifi = it.wifi.copy(ssids = ssids)) }
            logSetChange(
                "channel_wifi_ssids",
                old.wifi.ssids,
                new.wifi.ssids,
                R.string.log_wifi_ssids_changed,
                R.plurals.log_count_networks,
            )
        }

        override suspend fun updateWifiNotifyOnDiscovered(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(wifi = it.wifi.copy(notifyOnDiscovered = enabled)) }
            logToggle(
                "channel_wifi_discovered",
                old.wifi.notifyOnDiscovered,
                new.wifi.notifyOnDiscovered,
                R.string.log_subject_wifi_discovered,
            )
        }

        override suspend fun updateWifiNotifyOnLost(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(wifi = it.wifi.copy(notifyOnLost = enabled)) }
            logToggle("channel_wifi_lost", old.wifi.notifyOnLost, new.wifi.notifyOnLost, R.string.log_subject_wifi_lost)
        }

        override suspend fun updateWifiNotifyOnConnected(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(wifi = it.wifi.copy(notifyOnConnected = enabled)) }
            logToggle(
                "channel_wifi_connected",
                old.wifi.notifyOnConnected,
                new.wifi.notifyOnConnected,
                R.string.log_subject_wifi_connected,
            )
        }

        override suspend fun updateWifiNotifyOnDisconnected(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(wifi = it.wifi.copy(notifyOnDisconnected = enabled)) }
            logToggle(
                "channel_wifi_disconnected",
                old.wifi.notifyOnDisconnected,
                new.wifi.notifyOnDisconnected,
                R.string.log_subject_wifi_disconnected,
            )
        }

        override suspend fun updateSmsChannelEnabled(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(smsEnabled = enabled) }
            logToggle("channel_sms", old.smsEnabled, new.smsEnabled, R.string.log_subject_sms_events)
        }

        override suspend fun updateCallsChannelEnabled(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(calls = it.calls.copy(enabled = enabled)) }
            logToggle("channel_calls", old.calls.enabled, new.calls.enabled, R.string.log_subject_call_events)
        }

        override suspend fun updateCallsNotifyOnRinging(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(calls = it.calls.copy(notifyOnRinging = enabled)) }
            logToggle(
                "channel_calls_ringing",
                old.calls.notifyOnRinging,
                new.calls.notifyOnRinging,
                R.string.log_subject_calls_ringing,
            )
        }

        override suspend fun updateCallsNotifyOnStarted(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(calls = it.calls.copy(notifyOnStarted = enabled)) }
            logToggle(
                "channel_calls_started",
                old.calls.notifyOnStarted,
                new.calls.notifyOnStarted,
                R.string.log_subject_calls_started,
            )
        }

        override suspend fun updateCallsNotifyOnEnded(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(calls = it.calls.copy(notifyOnEnded = enabled)) }
            logToggle(
                "channel_calls_ended",
                old.calls.notifyOnEnded,
                new.calls.notifyOnEnded,
                R.string.log_subject_calls_ended,
            )
        }

        override suspend fun updateCallsNotifyOnMissed(enabled: Boolean) {
            val (old, new) = updateConfig { it.copy(calls = it.calls.copy(notifyOnMissed = enabled)) }
            logToggle(
                "channel_calls_missed",
                old.calls.notifyOnMissed,
                new.calls.notifyOnMissed,
                R.string.log_subject_calls_missed,
            )
        }

        /**
         * Submits a set-valued change: the old/new values are the LOSSLESS serialized sets (so a
         * count-preserving membership swap is not dropped as a no-op), while the rendered message
         * shows counts only.
         */
        private fun logSetChange(
            key: String,
            old: Set<String>,
            new: Set<String>,
            @StringRes text: Int,
            @PluralsRes count: Int,
        ) {
            settingsChangeLogger.submit(key, serializeSet(old), serializeSet(new)) { o, n ->
                val before = serializedSetCount(o)
                val after = serializedSetCount(n)
                uiText(text, pluralText(count, before, before), pluralText(count, after, after))
            }
        }

        // The count is written as a leading digits-only header before the first '\n', so it is
        // recovered exactly even when an element itself contains a newline (802.11 SSIDs may).
        private fun serializeSet(values: Set<String>): String = "${values.size}\n" + values.sorted().joinToString("\n")

        private fun serializedSetCount(value: String): Int = value.substringBefore('\n').toIntOrNull() ?: 0

        private companion object {
            private val EVENT_CHANNEL_CONFIG_KEY = stringPreferencesKey("event_channel_config")
        }
    }
