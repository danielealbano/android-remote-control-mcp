package com.danielealbano.androidremotecontrolmcp.services.shell

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ShellConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ShellLimit
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.data.repository.log
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.shell.approval.ElevationApprovalCoordinator
import com.danielealbano.androidremotecontrolmcp.services.shell.approval.ElevationApprovalNotifier
import com.danielealbano.androidremotecontrolmcp.services.shell.approval.ElevationVerdict
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.pluralText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import javax.inject.Inject

private const val MILLIS_PER_SECOND = 1000L
private const val REFUSED_PREFIX = "Refused: "
private const val DENIED_TEXT = "the user denied this elevated command."
private const val TIMED_OUT_TEXT = "the user did not answer the approval request within"
private const val CANCELLED_TEXT = "the MCP server is stopping, so the approval was cancelled."

data class ShellAuthorizationRequest(
    val command: String,
    val justification: String,
    val elevated: Boolean,
)

interface ShellCommandAuthorizer {
    suspend fun authorize(
        request: ShellAuthorizationRequest,
        config: ShellConfig,
        budgetMs: Long?,
    ): ElevationGrant?
}

class ShellCommandAuthorizerImpl
    @Inject
    constructor(
        private val approvals: ElevationApprovalCoordinator,
        private val notifier: ElevationApprovalNotifier,
        private val serverLog: ServerLogRepository,
    ) : ShellCommandAuthorizer {
        override suspend fun authorize(
            request: ShellAuthorizationRequest,
            config: ShellConfig,
            budgetMs: Long?,
        ): ElevationGrant? {
            CommandPatterns.firstBlocklistMatch(config.blocklist, request.command)?.let { pattern ->
                refuse(
                    request,
                    "${REFUSED_PREFIX}the command matches the shell blocklist pattern '$pattern'.",
                    uiText(R.string.log_shell_refusal_blocklist, pattern),
                )
            }
            return if (request.elevated) authorizeElevation(request, config, budgetMs) else null
        }

        private suspend fun authorizeElevation(
            request: ShellAuthorizationRequest,
            config: ShellConfig,
            budgetMs: Long?,
        ): ElevationGrant {
            if (!config.elevationEnabled) {
                refuse(
                    request,
                    "${REFUSED_PREFIX}elevated commands are disabled in the app's Shell settings.",
                    uiText(R.string.log_shell_refusal_disabled),
                )
            }
            val allowlisted = CommandPatterns.firstAllowlistMatch(config.allowlist, request.command) != null
            return when {
                config.autoAllowElevation -> ElevationGrant.AUTO_ALLOWED
                allowlisted -> ElevationGrant.ALLOWLISTED
                else -> askUser(request, config, budgetMs)
            }
        }

        private suspend fun askUser(
            request: ShellAuthorizationRequest,
            config: ShellConfig,
            budgetMs: Long?,
        ): ElevationGrant {
            if (!notifier.canNotify()) {
                refuse(
                    request,
                    "${REFUSED_PREFIX}the app cannot ask the user to approve this elevated command because its " +
                        "notifications are off.",
                    uiText(R.string.log_shell_refusal_no_notifications),
                )
            }
            val timeoutMs =
                listOfNotNull(config.limit(ShellLimit.APPROVAL_TIMEOUT_SECONDS)?.times(MILLIS_PER_SECOND), budgetMs)
                    .minOrNull()
            return when (val verdict = approvals.request(request.command, request.justification, timeoutMs)) {
                ElevationVerdict.APPROVED -> ElevationGrant.APPROVED
                else -> refuseFor(request, verdict, timeoutMs)
            }
        }

        private fun refuseFor(
            request: ShellAuthorizationRequest,
            verdict: ElevationVerdict,
            timeoutMs: Long?,
        ): Nothing {
            when (verdict) {
                ElevationVerdict.TIMED_OUT -> {
                    val seconds = (timeoutMs ?: 0L) / MILLIS_PER_SECOND
                    refuse(
                        request,
                        "$REFUSED_PREFIX$TIMED_OUT_TEXT $seconds seconds.",
                        pluralText(R.plurals.log_shell_refusal_timed_out, seconds.toInt(), seconds),
                    )
                }

                ElevationVerdict.CANCELLED -> {
                    refuse(request, "$REFUSED_PREFIX$CANCELLED_TEXT", uiText(R.string.log_shell_refusal_cancelled))
                }

                else -> {
                    refuse(request, "$REFUSED_PREFIX$DENIED_TEXT", uiText(R.string.log_shell_refusal_denied))
                }
            }
        }

        /** Refuses with [message] for the agent, logging [logReason] when the command is elevated. */
        private fun refuse(
            request: ShellAuthorizationRequest,
            message: String,
            logReason: UiText,
        ): Nothing {
            if (request.elevated) {
                serverLog.log(
                    ServerLogEntry.Type.SHELL,
                    R.string.log_shell_command_refused,
                    logReason,
                    request.justification,
                    request.command,
                )
            }
            throw McpToolException.PermissionDenied(message)
        }
    }
