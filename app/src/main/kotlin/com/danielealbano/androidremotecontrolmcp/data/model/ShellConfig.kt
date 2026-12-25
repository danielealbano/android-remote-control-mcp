package com.danielealbano.androidremotecontrolmcp.data.model

private const val DEFAULT_MAX_RUNNING = 16
private const val DEFAULT_MAX_FINISHED = 32
private const val DEFAULT_BACKGROUND_DEFAULT_MINUTES = 30
private const val DEFAULT_BACKGROUND_MAX_MINUTES = 120
private const val DEFAULT_APPROVAL_SECONDS = 60
private const val DEFAULT_FOREGROUND_SECONDS = 90
private const val DEFAULT_OUTPUT_PER_CALL_KIB = 64
private const val DEFAULT_OUTPUT_BUFFER_KIB = 1024
private const val DEFAULT_OUTPUT_MEMORY_CAP_MIB = 64
private const val MIN_APPROVAL_SECONDS = 10
private const val MIN_FOREGROUND_SECONDS = 10
private const val MIN_OUTPUT_PER_CALL_KIB = 4
private const val MIN_OUTPUT_BUFFER_KIB = 64
private const val KIB_PER_MIB = 1024

enum class ShellLimit(
    val key: String,
    val defaultValue: Int,
    val min: Int,
) {
    MAX_RUNNING_PROCESSES("shell_max_running_processes", DEFAULT_MAX_RUNNING, 1),
    MAX_FINISHED_PROCESSES("shell_max_finished_processes", DEFAULT_MAX_FINISHED, 0),
    BACKGROUND_TIMEOUT_DEFAULT_MINUTES(
        "shell_background_timeout_default_minutes",
        DEFAULT_BACKGROUND_DEFAULT_MINUTES,
        1,
    ),
    BACKGROUND_TIMEOUT_MAX_MINUTES(
        "shell_background_timeout_max_minutes",
        DEFAULT_BACKGROUND_MAX_MINUTES,
        1,
    ),
    APPROVAL_TIMEOUT_SECONDS(
        "shell_approval_timeout_seconds",
        DEFAULT_APPROVAL_SECONDS,
        MIN_APPROVAL_SECONDS,
    ),
    FOREGROUND_WAIT_SECONDS(
        "shell_foreground_wait_seconds",
        DEFAULT_FOREGROUND_SECONDS,
        MIN_FOREGROUND_SECONDS,
    ),
    OUTPUT_PER_CALL_KIB(
        "shell_output_per_call_kib",
        DEFAULT_OUTPUT_PER_CALL_KIB,
        MIN_OUTPUT_PER_CALL_KIB,
    ),
    OUTPUT_BUFFER_KIB(
        "shell_output_buffer_kib",
        DEFAULT_OUTPUT_BUFFER_KIB,
        MIN_OUTPUT_BUFFER_KIB,
    ),
    OUTPUT_MEMORY_CAP_MIB(
        "shell_output_memory_cap_mib",
        DEFAULT_OUTPUT_MEMORY_CAP_MIB,
        1,
    ),
    ;

    /** The boolean preference and ADB_CONFIGURE extra that switch this limit to unlimited. */
    val unlimitedKey: String get() = "${key}_unlimited"

    /** Whether [value] is a valid finite value of this limit. */
    fun isValid(value: Int): Boolean = value >= min
}

/** The limits whose combination the shell output memory cap ([ShellLimit.OUTPUT_MEMORY_CAP_MIB]) caps. */
val SHELL_OUTPUT_MEMORY_LIMITS: Set<ShellLimit> =
    setOf(ShellLimit.MAX_RUNNING_PROCESSES, ShellLimit.MAX_FINISHED_PROCESSES, ShellLimit.OUTPUT_BUFFER_KIB)

/** The limits of the cross-limit checks: the output memory factors and the memory cap itself. */
val SHELL_OUTPUT_CROSS_LIMITS: Set<ShellLimit> =
    SHELL_OUTPUT_MEMORY_LIMITS + ShellLimit.OUTPUT_MEMORY_CAP_MIB

enum class ShellPatternKind {
    BLOCKLIST,
    ALLOWLIST,
}

data class ShellConfig(
    val elevationEnabled: Boolean = false,
    val autoAllowElevation: Boolean = false,
    val blocklist: List<String> = emptyList(),
    val allowlist: List<String> = emptyList(),
    val limits: Map<ShellLimit, Int> = emptyMap(),
    val unlimitedLimits: Set<ShellLimit> = emptySet(),
) {
    /** The value of [limit], or null when it is unlimited. */
    fun limit(limit: ShellLimit): Int? = if (limit in unlimitedLimits) null else limits[limit] ?: limit.defaultValue

    /** This config with [limit] set to a finite [value], or to unlimited when [value] is null. */
    fun withLimit(
        limit: ShellLimit,
        value: Int?,
    ): ShellConfig =
        if (value == null) {
            copy(unlimitedLimits = unlimitedLimits + limit)
        } else {
            copy(limits = limits + (limit to value), unlimitedLimits = unlimitedLimits - limit)
        }

    /**
     * The timeout in minutes of a background command that does not pass timeout_minutes: the default limit, bounded
     * by the maximum limit when that is finite; null when the default limit is unlimited.
     */
    val backgroundTimeoutDefaultMinutes: Int?
        get() {
            val default = limit(ShellLimit.BACKGROUND_TIMEOUT_DEFAULT_MINUTES) ?: return null
            val max = limit(ShellLimit.BACKGROUND_TIMEOUT_MAX_MINUTES) ?: return default
            return minOf(default, max)
        }

    /** The output memory, in KiB, the limits allow, or null when a factor is unlimited. */
    fun outputMemoryKib(): Long? {
        val running = limit(ShellLimit.MAX_RUNNING_PROCESSES)
        val finished = limit(ShellLimit.MAX_FINISHED_PROCESSES)
        val buffer = limit(ShellLimit.OUTPUT_BUFFER_KIB)
        if (running == null || finished == null || buffer == null) return null
        return (running.toLong() + finished) * buffer
    }

    /** The output memory, in KiB, the limits allow with [limit] set to [value] (null = unlimited). */
    fun outputMemoryKib(
        limit: ShellLimit,
        value: Int?,
    ): Long? = withLimit(limit, value).outputMemoryKib()
}
