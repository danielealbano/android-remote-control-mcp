package com.danielealbano.androidremotecontrolmcp.services.shell

import android.content.Context
import android.os.IBinder
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.repository.ShellSettings
import com.danielealbano.androidremotecontrolmcp.utils.getPackageInfoCompat
import rikka.shizuku.ShizukuProvider

private const val TAG = "MCP:ShizukuHelperFailures"

/** The Shizuku server binder and the Shizuku app's version code at one moment; the version is null when unreadable. */
internal data class ShizukuIdentity(
    val server: IBinder?,
    val appVersion: Long?,
)

/** How long a failure of the shell helper is remembered. */
internal enum class HelperFailureMemory {
    /** Not at all: the Shizuku server or app changed while the helper was starting. */
    NONE,

    /** Until Shizuku or the app restarts: the Shizuku app's version cannot be read. */
    THIS_RUN,

    /** Across app restarts, until the Shizuku app's version changes. */
    SHIZUKU_VERSION,
}

/** The Shizuku app's version code, or null when the app cannot read it (not installed, or not visible to the app). */
internal fun readShizukuAppVersion(context: Context): Long? =
    runCatching {
        context.packageManager
            .getPackageInfoCompat(ShizukuProvider.MANAGER_APPLICATION_ID, 0)
            .longVersionCode
    }.getOrNull()

/**
 * Remembers that Shizuku did not start the shell helper: stored across app restarts with the Shizuku app's version,
 * until that version changes, which is checked at every elevated command; when the version cannot be read, for the
 * Shizuku server it happened on, until Shizuku or the app restarts. The caller serializes the calls.
 */
internal class ShizukuHelperFailures(
    private val settings: ShellSettings,
    private val currentServer: () -> IBinder?,
    private val currentAppVersion: () -> Long?,
) {
    private var seen: ShizukuIdentity? = null
    private var storedFailureLogged = false

    fun current(): ShizukuIdentity = ShizukuIdentity(currentServer(), currentAppVersion())

    /** Whether the helper is known not to start for [now]; a changed Shizuku app version forgets the failure. */
    suspend fun knownToFail(now: ShizukuIdentity): Boolean {
        if (seen?.appVersion != now.appVersion) seen = null
        val stored = now.appVersion?.let { storedVersion() }
        if (stored != null && stored != now.appVersion) store(null)
        val storedForThisVersion = stored != null && stored == now.appVersion
        if (storedForThisVersion && !storedFailureLogged) {
            storedFailureLogged = true
            Log.i(
                TAG,
                "Shizuku did not start the shell helper before with this Shizuku app (version $stored); elevated " +
                    "commands run through Shizuku's process API until the Shizuku app changes",
            )
        }
        val seenOnThisServer = now.server != null && now.server === seen?.server
        return storedForThisVersion || seenOnThisServer
    }

    /** Remembers that the helper did not start since [before], unless the Shizuku server or app changed meanwhile. */
    suspend fun remember(before: ShizukuIdentity): HelperFailureMemory {
        val now = current()
        val unchanged = before.server != null && before.server === now.server && before.appVersion == now.appVersion
        val memory =
            when {
                !unchanged -> HelperFailureMemory.NONE
                before.appVersion == null -> HelperFailureMemory.THIS_RUN
                else -> HelperFailureMemory.SHIZUKU_VERSION
            }
        if (memory != HelperFailureMemory.NONE) seen = before
        if (memory == HelperFailureMemory.SHIZUKU_VERSION) store(before.appVersion)
        return memory
    }

    private suspend fun storedVersion(): Long? =
        runCatching { settings.getShizukuHelperFailedVersion() }
            .onFailure { Log.w(TAG, "Could not read the stored Shizuku helper failure", it) }
            .getOrNull()

    private suspend fun store(version: Long?) {
        runCatching { settings.setShizukuHelperFailedVersion(version) }
            .onFailure { Log.w(TAG, "Could not store the Shizuku helper failure", it) }
    }
}
