package com.danielealbano.androidremotecontrolmcp.integration

/**
 * Recognizes, in the output of cloudflared, a quick tunnel that failed because of Cloudflare or of the network of the
 * machine running the test, not because of the app: trycloudflare.com refusing it with HTTP 429, or a DNS lookup that
 * failed. [CloudflareTunnelIntegrationTest] skips instead of failing when every attempt failed this way.
 */
internal object CloudflareOutage {
    private val RATE_LIMITED = Regex("""\bstatus 429\b|\b429 Too Many Requests\b""")

    // The errors Go's resolver reports for a lookup: an unknown name, a failing DNS server or no answer in time
    private val DNS_FAILED = Regex("""\blookup \S+.*: (no such host|server misbehaving|i/o timeout)""")

    /** The outage the [lines] of cloudflared output report, or null when they report none. */
    fun reason(lines: List<String>): String? =
        when {
            lines.any { RATE_LIMITED.containsMatchIn(it) } -> "rate limited by Cloudflare (HTTP 429)"
            lines.any { DNS_FAILED.containsMatchIn(it) } -> "DNS lookup failed"
            else -> null
        }
}
