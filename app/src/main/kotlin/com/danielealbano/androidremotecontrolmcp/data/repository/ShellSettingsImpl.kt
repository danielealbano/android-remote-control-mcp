package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ShellConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ShellLimit
import com.danielealbano.androidremotecontrolmcp.data.model.ShellPatternKind
import com.danielealbano.androidremotecontrolmcp.services.shell.ShizukuProviderSwitch
import com.danielealbano.androidremotecontrolmcp.utils.pluralText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject

internal val SHELL_ELEVATION_ENABLED_KEY = booleanPreferencesKey("shell_elevation_enabled")
internal val SHELL_AUTO_ALLOW_ELEVATION_KEY = booleanPreferencesKey("shell_auto_allow_elevation")
internal val SHELL_BLOCKLIST_KEY = stringPreferencesKey("shell_blocklist")
internal val SHELL_ALLOWLIST_KEY = stringPreferencesKey("shell_allowlist")
internal val SHELL_SHIZUKU_HELPER_FAILED_VERSION_KEY = longPreferencesKey("shell_shizuku_helper_failed_version")

private val SHELL_PATTERNS_SERIALIZER = ListSerializer(String.serializer())

private const val UNLIMITED_LOG_VALUE = "unlimited"

internal fun shellLimitKey(limit: ShellLimit): Preferences.Key<Int> = intPreferencesKey(limit.key)

internal fun shellLimitUnlimitedKey(limit: ShellLimit): Preferences.Key<Boolean> {
    val key = limit.unlimitedKey
    return booleanPreferencesKey(key)
}

internal fun logValue(value: Int?): String = value?.toString() ?: UNLIMITED_LOG_VALUE

internal fun logText(value: String): Any = if (value == UNLIMITED_LOG_VALUE) uiText(R.string.limit_unlimited) else value

internal fun parseShellPatternsOrNull(json: String): List<String>? =
    runCatching { Json.decodeFromString(SHELL_PATTERNS_SERIALIZER, json) }.getOrNull()

internal fun normalizeShellPatterns(patterns: List<String>): List<String> =
    patterns
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

internal fun mapShellConfig(prefs: Preferences): ShellConfig =
    ShellConfig(
        elevationEnabled = prefs[SHELL_ELEVATION_ENABLED_KEY] ?: false,
        autoAllowElevation = prefs[SHELL_AUTO_ALLOW_ELEVATION_KEY] ?: false,
        blocklist = prefs[SHELL_BLOCKLIST_KEY]?.let(::parseShellPatternsOrNull).orEmpty(),
        allowlist = prefs[SHELL_ALLOWLIST_KEY]?.let(::parseShellPatternsOrNull).orEmpty(),
        limits =
            ShellLimit.entries
                .mapNotNull { limit -> prefs[shellLimitKey(limit)]?.takeIf(limit::isValid)?.let { limit to it } }
                .toMap(),
        unlimitedLimits = ShellLimit.entries.filter { prefs[shellLimitUnlimitedKey(it)] == true }.toSet(),
    )

class ShellSettingsImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val settingsChangeLogger: SettingsChangeLogger,
        private val shizukuProviderSwitch: ShizukuProviderSwitch,
    ) : ShellSettings {
        override suspend fun updateShellElevationEnabled(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[SHELL_ELEVATION_ENABLED_KEY] ?: false
                prefs[SHELL_ELEVATION_ENABLED_KEY] = enabled
                settingsChangeLogger.submitToggle(
                    SHELL_ELEVATION_ENABLED_KEY.name,
                    old,
                    enabled,
                    R.string.log_subject_shell_elevation,
                    R.string.log_setting_allowed,
                    R.string.log_setting_disallowed,
                )
                shizukuProviderSwitch.setEnabled(enabled)
            }
        }

        override suspend fun syncShizukuProvider() {
            dataStore.edit { prefs -> shizukuProviderSwitch.setEnabled(prefs[SHELL_ELEVATION_ENABLED_KEY] ?: false) }
        }

        override suspend fun getShizukuHelperFailedVersion(): Long? {
            val prefs = dataStore.data.first()
            return prefs[SHELL_SHIZUKU_HELPER_FAILED_VERSION_KEY]
        }

        override suspend fun setShizukuHelperFailedVersion(versionCode: Long?) {
            dataStore.edit { prefs ->
                if (versionCode == null) {
                    prefs.remove(SHELL_SHIZUKU_HELPER_FAILED_VERSION_KEY)
                } else {
                    prefs[SHELL_SHIZUKU_HELPER_FAILED_VERSION_KEY] = versionCode
                }
            }
        }

        override suspend fun updateShellAutoAllowElevation(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[SHELL_AUTO_ALLOW_ELEVATION_KEY] ?: false
                prefs[SHELL_AUTO_ALLOW_ELEVATION_KEY] = enabled
                settingsChangeLogger.submitToggle(
                    SHELL_AUTO_ALLOW_ELEVATION_KEY.name,
                    old,
                    enabled,
                    R.string.log_subject_shell_auto_allow,
                )
            }
        }

        override suspend fun updateShellBlocklist(patterns: List<String>) {
            editShellPatterns(ShellPatternKind.BLOCKLIST) { patterns }
        }

        override suspend fun updateShellAllowlist(patterns: List<String>) {
            editShellPatterns(ShellPatternKind.ALLOWLIST) { patterns }
        }

        override suspend fun editShellPatterns(
            kind: ShellPatternKind,
            change: (List<String>) -> List<String>,
        ) {
            val blocklist = kind == ShellPatternKind.BLOCKLIST
            val key = if (blocklist) SHELL_BLOCKLIST_KEY else SHELL_ALLOWLIST_KEY
            val text = if (blocklist) R.plurals.log_shell_blocklist_updated else R.plurals.log_shell_allowlist_updated
            dataStore.edit { prefs ->
                val old = prefs[key]?.let(::parseShellPatternsOrNull).orEmpty()
                val normalized = normalizeShellPatterns(change(old))
                prefs[key] = Json.encodeToString(SHELL_PATTERNS_SERIALIZER, normalized)
                settingsChangeLogger.submit(key.name, old.joinToString("\n"), normalized.joinToString("\n")) { _, _ ->
                    pluralText(text, normalized.size, normalized.size)
                }
            }
        }

        override suspend fun updateShellLimit(
            limit: ShellLimit,
            value: Int,
        ): Result<Int> {
            if (!limit.isValid(value)) {
                return Result.failure(IllegalArgumentException("Must be at least ${limit.min}"))
            }
            var result = Result.success(value)
            dataStore.edit { prefs -> result = applyShellLimit(prefs, limit, value, settingsChangeLogger) }
            return result
        }

        override suspend fun updateShellLimitUnlimited(
            limit: ShellLimit,
            unlimited: Boolean,
        ): Result<Unit> {
            var result = Result.success(Unit)
            dataStore.edit { prefs -> result = applyShellLimitUnlimited(prefs, limit, unlimited, settingsChangeLogger) }
            return result
        }
    }
