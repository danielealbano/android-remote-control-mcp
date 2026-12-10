package com.danielealbano.androidremotecontrolmcp.services.shell

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.data.repository.log
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.uiText

internal class ShellAudit(
    private val serverLog: ServerLogRepository,
) {
    fun notStarted(
        launch: ShellLaunch,
        reason: UiText,
    ) {
        val elevation = launch.elevation ?: return
        serverLog.log(
            ServerLogEntry.Type.SHELL,
            R.string.log_shell_not_started,
            uiText(GRANT_TEXT.getValue(elevation.grant)),
            reason,
            elevation.justification,
            launch.command,
        )
    }

    fun starting(process: ShellProcess) {
        val elevation = process.launch.elevation ?: return
        serverLog.log(
            ServerLogEntry.Type.SHELL,
            R.string.log_shell_starting,
            uiText(GRANT_TEXT.getValue(elevation.grant)),
            "${process.id}",
            process.backend.kind.wireName,
            elevation.justification,
            process.launch.command,
        )
    }

    fun failedToStart(
        process: ShellProcess,
        reason: UiText,
    ) {
        if (!process.launch.elevated) return
        serverLog.log(ServerLogEntry.Type.SHELL, R.string.log_shell_failed_to_start, "${process.id}", reason)
    }

    fun ended(process: ShellProcess) {
        if (!process.launch.elevated) return
        val snapshot = process.snapshot()
        val state = uiText(STATE_TEXT.getValue(snapshot.state))
        val code: Any = snapshot.exitCode?.toString() ?: uiText(R.string.log_shell_exit_code_none)
        val failure = snapshot.failureText
        if (failure == null) {
            serverLog.log(ServerLogEntry.Type.SHELL, R.string.log_shell_ended, "${snapshot.id}", state, code)
        } else {
            serverLog.log(
                ServerLogEntry.Type.SHELL,
                R.string.log_shell_ended_failure,
                "${snapshot.id}",
                state,
                code,
                failure,
            )
        }
    }
}

/** How an elevated command was allowed, as the log says it. */
internal val GRANT_TEXT: Map<ElevationGrant, Int> =
    mapOf(
        ElevationGrant.AUTO_ALLOWED to R.string.log_shell_grant_auto_allowed,
        ElevationGrant.ALLOWLISTED to R.string.log_shell_grant_allowlisted,
        ElevationGrant.APPROVED to R.string.log_shell_grant_approved,
    )

/** The state a process ended in, as the log says it. */
internal val STATE_TEXT: Map<ShellProcessState, Int> =
    mapOf(
        ShellProcessState.RUNNING to R.string.log_shell_state_running,
        ShellProcessState.EXITED to R.string.log_shell_state_exited,
        ShellProcessState.KILLED to R.string.log_shell_state_killed,
        ShellProcessState.TIMED_OUT to R.string.log_shell_state_timed_out,
        ShellProcessState.FAILED to R.string.log_shell_state_failed,
    )
