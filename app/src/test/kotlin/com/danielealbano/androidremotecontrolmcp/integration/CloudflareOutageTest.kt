package com.danielealbano.androidremotecontrolmcp.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CloudflareOutage")
class CloudflareOutageTest {
    @Test
    fun `the status 429 line of cloudflared is a rate limit`() {
        // As cloudflared printed it when trycloudflare.com refused a quick tunnel in CI
        val lines = listOf(REQUESTING, "quick tunnel provisioning failed with status 429")

        assertEquals(RATE_LIMITED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `429 Too Many Requests is a rate limit`() {
        val lines = listOf("""{"level":"error","error":"429 Too Many Requests","message":"failed"}""")

        assertEquals(RATE_LIMITED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `an unknown name in a lookup is a DNS failure`() {
        val lines = listOf("$POST: dial tcp: lookup api.trycloudflare.com on 127.0.0.53:53: no such host")

        assertEquals(DNS_FAILED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `an unknown name in a lookup without a server is a DNS failure`() {
        val lines = listOf("$POST: dial tcp: lookup api.trycloudflare.com: no such host")

        assertEquals(DNS_FAILED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `a failing DNS server is a DNS failure`() {
        val lines = listOf("$POST: dial tcp: lookup api.trycloudflare.com on 127.0.0.53:53: server misbehaving")

        assertEquals(DNS_FAILED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `a lookup that timed out is a DNS failure`() {
        val lines = listOf("$POST: dial tcp: lookup api.trycloudflare.com on 8.8.8.8:53: read udp: i/o timeout")

        assertEquals(DNS_FAILED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `a rate limit wins over a DNS failure in the same output`() {
        val lines = listOf("$POST: lookup api.trycloudflare.com: no such host", "failed with status 429")

        assertEquals(RATE_LIMITED, CloudflareOutage.reason(lines))
    }

    @Test
    fun `a connection that timed out without a lookup is no outage`() {
        val lines = listOf("$POST: dial tcp 104.16.230.132:443: i/o timeout")

        assertNull(CloudflareOutage.reason(lines))
    }

    @Test
    fun `another status is no outage`() {
        val lines = listOf("quick tunnel provisioning failed with status 500", "status 4290")

        assertNull(CloudflareOutage.reason(lines))
    }

    @Test
    fun `no output is no outage`() {
        assertNull(CloudflareOutage.reason(emptyList()))
    }

    private companion object {
        const val RATE_LIMITED = "rate limited by Cloudflare (HTTP 429)"
        const val DNS_FAILED = "DNS lookup failed"
        const val REQUESTING = """{"level":"info","message":"Requesting new quick Tunnel on trycloudflare.com..."}"""
        const val POST = """failed to request quick Tunnel: Post "https://api.trycloudflare.com/tunnel""""
    }
}
