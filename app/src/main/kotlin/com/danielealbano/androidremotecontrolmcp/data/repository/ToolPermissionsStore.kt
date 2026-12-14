package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig

private val TOOL_PERMISSIONS_KEY = stringPreferencesKey("tool_permissions")
private val SEEDED_OFF_BY_DEFAULT_TOOLS_KEY = stringSetPreferencesKey("seeded_off_by_default_tools")

/**
 * The stored tool permissions. A tool of [ToolPermissionsConfig.OFF_BY_DEFAULT_TOOLS] that was never added to the
 * disabled tools, because the permissions were stored before the tool existed, is added here.
 */
internal fun readToolPermissions(prefs: Preferences): ToolPermissionsConfig {
    val stored = ToolPermissionsConfig.fromJsonOrDefault(prefs[TOOL_PERMISSIONS_KEY])
    val notSeeded = ToolPermissionsConfig.OFF_BY_DEFAULT_TOOLS - prefs[SEEDED_OFF_BY_DEFAULT_TOOLS_KEY].orEmpty()
    return stored.copy(disabledTools = stored.disabledTools + notSeeded)
}

/** Stores [config] and records that the off-by-default tools were added once, so a tool turned on stays on. */
internal fun writeToolPermissions(
    prefs: MutablePreferences,
    config: ToolPermissionsConfig,
) {
    prefs[TOOL_PERMISSIONS_KEY] = config.toJson()
    prefs[SEEDED_OFF_BY_DEFAULT_TOOLS_KEY] = ToolPermissionsConfig.OFF_BY_DEFAULT_TOOLS
}
