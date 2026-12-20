package com.danielealbano.androidremotecontrolmcp.services.tunnel.arctunnel

import android.content.res.Resources
import android.icu.text.ListFormatter
import com.danielealbano.androidremotecontrolmcp.R
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

/** The text of a tunnel service problem, in Italian, the language the tests use. */
@DisplayName("arcTunnelProblemText")
class ArcTunnelProblemTextTest {
    private val resources = mockk<Resources>()
    private val listFormatter = mockk<ListFormatter>()

    @BeforeEach
    fun setUp() {
        mockkStatic(ListFormatter::class)
        every { ListFormatter.getInstance(any<Locale>()) } returns listFormatter
        every { listFormatter.format(listOf("Tunnels", "Database")) } returns "Tunnels e Database"
        every { resources.configuration } returns
            mockk { every { locales } returns mockk { every { get(0) } returns Locale.ITALIAN } }
        every { resources.getString(R.string.arc_tunnel_state_degraded) } returns "rallentato"
        every { resources.getString(R.string.arc_tunnel_state_downtime) } returns "non funzionante"
        every { resources.getString(R.string.arc_tunnel_state_maintenance) } returns "in manutenzione"
        listOf("non funzionante", "in manutenzione", "partial_outage").forEach { state ->
            every { resources.getString(R.string.server_arc_tunnel_status_body, state) } returns
                "Il servizio segnala: $state."
        }
        listOf("Tunnels e Database", "Tunnels").forEach { affected ->
            val body = R.string.server_arc_tunnel_status_body_affected
            every { resources.getString(body, "rallentato", affected) } returns
                "Il servizio segnala: rallentato. Coinvolti: $affected."
        }
    }

    @AfterEach
    fun tearDown() = unmockkStatic(ListFormatter::class)

    @Test
    fun `every state the status page reports is translated`() {
        assertEquals(setOf("degraded", "downtime", "maintenance"), ARC_TUNNEL_STATE_TEXT.keys)
        assertEquals(
            "Il servizio segnala: non funzionante.",
            arcTunnelProblemText(ArcTunnelServiceProblem("downtime", emptyList()), resources),
        )
        assertEquals(
            "Il servizio segnala: in manutenzione.",
            arcTunnelProblemText(ArcTunnelServiceProblem("maintenance", emptyList()), resources),
        )
    }

    @Test
    fun `a state never reported before stays as the page writes it`() {
        assertEquals(
            "Il servizio segnala: partial_outage.",
            arcTunnelProblemText(ArcTunnelServiceProblem("partial_outage", emptyList()), resources),
        )
    }

    @Test
    fun `the affected services are one list of the user's language, a single one as it is`() {
        assertEquals(
            "Il servizio segnala: rallentato. Coinvolti: Tunnels e Database.",
            arcTunnelProblemText(ArcTunnelServiceProblem("degraded", listOf("Tunnels", "Database")), resources),
        )
        assertEquals(
            "Il servizio segnala: rallentato. Coinvolti: Tunnels.",
            arcTunnelProblemText(ArcTunnelServiceProblem("degraded", listOf("Tunnels")), resources),
        )
    }
}
