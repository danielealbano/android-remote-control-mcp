package com.danielealbano.androidremotecontrolmcp.data.repository

import com.danielealbano.androidremotecontrolmcp.data.model.ShellLimit
import com.danielealbano.androidremotecontrolmcp.data.model.ShellPatternKind

interface ShellSettings {
    suspend fun updateShellElevationEnabled(enabled: Boolean)

    suspend fun updateShellAutoAllowElevation(enabled: Boolean)

    suspend fun updateShellBlocklist(patterns: List<String>)

    suspend fun updateShellAllowlist(patterns: List<String>)

    suspend fun editShellPatterns(
        kind: ShellPatternKind,
        change: (List<String>) -> List<String>,
    )

    suspend fun updateShellLimit(
        limit: ShellLimit,
        value: Int,
    ): Result<Int>

    /** Switches [limit] to unlimited (true) or back to its stored finite value (false). */
    suspend fun updateShellLimitUnlimited(
        limit: ShellLimit,
        unlimited: Boolean,
    ): Result<Unit>

    suspend fun syncShizukuProvider()

    /** The version code of the Shizuku app with which Shizuku did not start the shell helper, or null. */
    suspend fun getShizukuHelperFailedVersion(): Long?

    /** Stores, or with null clears, the version code of the Shizuku app with which the shell helper did not start. */
    suspend fun setShizukuHelperFailedVersion(versionCode: Long?)
}
