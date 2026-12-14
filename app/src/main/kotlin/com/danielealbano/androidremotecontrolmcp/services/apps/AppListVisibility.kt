package com.danielealbano.androidremotecontrolmcp.services.apps

internal data class AppListVisibility(
    val visibleCount: Int,
    val possiblyLimited: Boolean,
)

/**
 * An empty or self-only result is a useful hint, not proof that an OEM permission was denied.
 * A longer list is not proof that every installed package is visible.
 */
internal fun summarizeAppListVisibility(
    ownPackage: String,
    visiblePackages: List<String>,
): AppListVisibility =
    AppListVisibility(
        visibleCount = visiblePackages.size,
        possiblyLimited = visiblePackages.none { it != ownPackage },
    )
