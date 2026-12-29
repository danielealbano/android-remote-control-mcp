package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.content.pm.PackageManager
import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.mcp.tools.OpenAppHandler
import com.danielealbano.androidremotecontrolmcp.mcp.tools.SCREEN_STATE_SCREENSHOT_INDICATOR
import com.danielealbano.androidremotecontrolmcp.mcp.tools.toolActionTextRes
import com.danielealbano.androidremotecontrolmcp.utils.getApplicationInfoCompat

/** The banner shows the tool's action, never its arguments. Only open_app may show an installed app's own label. */
internal fun toolCallIndicatorText(
    toolName: String,
    resources: Resources,
    appPackageId: String? = null,
    packageManager: PackageManager? = null,
): String {
    val action =
        when (toolName) {
            SCREEN_STATE_SCREENSHOT_INDICATOR -> R.string.tool_call_action_screenshot
            else -> toolActionTextRes(toolName) ?: R.string.tool_call_action_generic
        }
    val appName =
        if (toolName == OpenAppHandler.TOOL_NAME && appPackageId != null && packageManager != null) {
            installedAppLabel(packageManager, appPackageId)
        } else {
            null
        }
    return if (appName != null) {
        resources.getString(R.string.tool_call_action_open_named_app, appName)
    } else {
        resources.getString(action)
    }
}

// Control characters and line breaks become a space
private val LABEL_BREAKS = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+")

// Unicode format characters (category Cf: direction marks and overrides, zero-width spaces, byte order marks, tags)
// are dropped, except the zero-width non-joiner and joiner that Indic scripts and emoji sequences need, so a
// subdivision flag loses its tags and shows as a plain flag
private val LABEL_FORMAT_CHARACTERS = Regex("(?![\\u200C\\u200D])\\p{Cf}")
private const val MAX_APP_LABEL_LENGTH = 48

internal fun installedAppLabel(
    packageManager: PackageManager,
    packageId: String,
): String? {
    val label =
        runCatching {
            val info = packageManager.getApplicationInfoCompat(packageId, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrNull().orEmpty()

    val cleanLabel = LABEL_BREAKS.replace(LABEL_FORMAT_CHARACTERS.replace(label, ""), " ").trim()
    // Android may return the package itself when an app has no display label.
    if (cleanLabel.isEmpty() || cleanLabel == packageId) return null
    val length = cleanLabel.codePointCount(0, cleanLabel.length)
    return if (length > MAX_APP_LABEL_LENGTH) {
        cleanLabel.substring(0, cleanLabel.offsetByCodePoints(0, MAX_APP_LABEL_LENGTH)) + "…"
    } else {
        cleanLabel
    }
}
