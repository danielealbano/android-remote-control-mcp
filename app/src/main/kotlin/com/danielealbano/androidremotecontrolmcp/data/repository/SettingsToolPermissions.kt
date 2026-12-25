package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.preferences.core.MutablePreferences
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.utils.uiText

internal fun updateToolEnabledIn(
    prefs: MutablePreferences,
    toolName: String,
    enabled: Boolean,
    logger: SettingsChangeLogger,
) {
    val current = readToolPermissions(prefs)
    val updated =
        if (enabled) {
            current.copy(disabledTools = current.disabledTools - toolName)
        } else {
            current.copy(disabledTools = current.disabledTools + toolName)
        }
    writeToolPermissions(prefs, updated)
    logToolPermissionsDiff(logger, current, updated)
}

internal fun updateParamEnabledIn(
    prefs: MutablePreferences,
    toolName: String,
    paramName: String,
    enabled: Boolean,
    logger: SettingsChangeLogger,
) {
    val current = readToolPermissions(prefs)
    val currentParams = current.disabledParams[toolName] ?: emptySet()
    val newParams = if (enabled) currentParams - paramName else currentParams + paramName
    val newDisabledParams =
        if (newParams.isEmpty()) {
            current.disabledParams - toolName
        } else {
            current.disabledParams + (toolName to newParams)
        }
    val updated = current.copy(disabledParams = newDisabledParams)
    writeToolPermissions(prefs, updated)
    logToolPermissionsDiff(logger, current, updated)
}

internal fun editPrivacyConfigIn(
    prefs: MutablePreferences,
    transform: (PrivacyModeConfig) -> PrivacyModeConfig,
    logger: SettingsChangeLogger,
) {
    val current = PrivacyModeConfig.fromJsonOrDefault(prefs[PRIVACY_MODE_CONFIG_KEY])
    val updated = transform(current)
    prefs[PRIVACY_MODE_CONFIG_KEY] = updated.toJson()
    logPrivacyModeDiff(logger, current, updated)
}

internal fun logToolPermissionsDiff(
    logger: SettingsChangeLogger,
    old: ToolPermissionsConfig,
    new: ToolPermissionsConfig,
) {
    (new.disabledTools - old.disabledTools).forEach { tool ->
        logger.submit("tool:$tool", "enabled", "disabled") { _, _ -> uiText(R.string.log_tool_disabled, tool) }
    }
    (old.disabledTools - new.disabledTools).forEach { tool ->
        logger.submit("tool:$tool", "disabled", "enabled") { _, _ -> uiText(R.string.log_tool_enabled, tool) }
    }
    (new.disabledParams.keys + old.disabledParams.keys).forEach { tool ->
        val oldParams = old.disabledParams[tool].orEmpty()
        val newParams = new.disabledParams[tool].orEmpty()
        (newParams - oldParams).forEach { param ->
            logger.submit("param:$tool:$param", "enabled", "disabled") { _, _ ->
                uiText(R.string.log_tool_param_disabled, param, tool)
            }
        }
        (oldParams - newParams).forEach { param ->
            logger.submit("param:$tool:$param", "disabled", "enabled") { _, _ ->
                uiText(R.string.log_tool_param_enabled, param, tool)
            }
        }
    }
}

internal fun logPrivacyModeDiff(
    logger: SettingsChangeLogger,
    old: PrivacyModeConfig,
    new: PrivacyModeConfig,
) {
    if (old.enabled != new.enabled) {
        logger.submitToggle("privacy_enabled", old.enabled, new.enabled, R.string.log_subject_privacy_mode)
    }
    (new.disabledCategories - old.disabledCategories).forEach { category ->
        logger.submit("privacy_category:${category.name}", "enabled", "disabled") { _, _ ->
            uiText(R.string.log_privacy_category_disabled, category.name)
        }
    }
    (old.disabledCategories - new.disabledCategories).forEach { category ->
        logger.submit("privacy_category:${category.name}", "disabled", "enabled") { _, _ ->
            uiText(R.string.log_privacy_category_enabled, category.name)
        }
    }
    if (old.redactionMode != new.redactionMode) {
        logger.submit("privacy_redaction_mode", old.redactionMode.name, new.redactionMode.name) { o, n ->
            uiText(R.string.log_privacy_redaction_mode_changed, o, n)
        }
    }
    if (old.placeholderFormat != new.placeholderFormat) {
        logger.submit("privacy_placeholder_format", old.placeholderFormat.name, new.placeholderFormat.name) { o, n ->
            uiText(R.string.log_privacy_placeholder_format_changed, o, n)
        }
    }
}
