package com.danielealbano.androidremotecontrolmcp.services.tunnel.arctunnel

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.formatList

/**
 * The text of [problem] for the user, in the language of [resources], on the Server tab and in its notification: the
 * states the status page reports are translated, a state it never reported before and the names of the affected
 * services stay as the page writes them.
 */
fun arcTunnelProblemText(
    problem: ArcTunnelServiceProblem,
    resources: Resources,
): String {
    val state = ARC_TUNNEL_STATE_TEXT[problem.state]?.let(resources::getString) ?: problem.state
    return if (problem.affected.isEmpty()) {
        resources.getString(R.string.server_arc_tunnel_status_body, state)
    } else {
        val affected = formatList(problem.affected, resources.configuration.locales[0])
        resources.getString(R.string.server_arc_tunnel_status_body_affected, state, affected)
    }
}

/** The text of each state the status page reports (its `aggregate_state`) other than operational. */
internal val ARC_TUNNEL_STATE_TEXT: Map<String, Int> =
    mapOf(
        "degraded" to R.string.arc_tunnel_state_degraded,
        "downtime" to R.string.arc_tunnel_state_downtime,
        "maintenance" to R.string.arc_tunnel_state_maintenance,
    )
