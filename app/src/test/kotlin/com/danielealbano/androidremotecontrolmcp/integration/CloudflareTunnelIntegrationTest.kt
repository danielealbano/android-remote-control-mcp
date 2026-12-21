package com.danielealbano.androidremotecontrolmcp.integration

import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelStatus
import com.danielealbano.androidremotecontrolmcp.services.tunnel.CloudflareTunnelProvider
import com.danielealbano.androidremotecontrolmcp.services.tunnel.CloudflaredBinaryResolver
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Assumptions.abort
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

/**
 * Integration test that starts a real Cloudflare Quick Tunnel.
 *
 * Requires the `cloudflared` binary to be installed on the host machine.
 * This test FAILs (not skips) if the binary is not found.
 *
 * The test starts a simple standalone HTTP test server on a random local port,
 * creates a tunnel to it, and verifies the tunnel URL returns the expected
 * response.
 *
 * It is skipped, not failed, when Cloudflare or DNS is at fault: every quick tunnel attempt was refused with
 * HTTP 429 or failed a DNS lookup ([CloudflareOutage]), or the DNS name of the tunnel never resolved.
 */
@DisplayName("CloudflareTunnelIntegrationTest")
@Timeout(value = TUNNEL_TEST_TIMEOUT_SECONDS, unit = TimeUnit.SECONDS)
class CloudflareTunnelIntegrationTest {
    private lateinit var binaryResolver: CloudflaredBinaryResolver
    private lateinit var provider: CloudflareTunnelProvider
    private var testServer: ServerSocket? = null
    private var testServerThread: Thread? = null

    @BeforeEach
    fun setUp() {
        val binaryPath =
            HostCloudflareBinaryResolver().resolve()
                ?: fail(
                    "cloudflared binary not found on host. " +
                        "Install it: https://developers.cloudflare.com/" +
                        "cloudflare-one/connections/connect-networks/downloads/",
                )

        binaryResolver =
            object : CloudflaredBinaryResolver {
                override fun resolve(): String = binaryPath
            }
        provider = CloudflareTunnelProvider(binaryResolver = binaryResolver)
    }

    @AfterEach
    fun tearDown() {
        // Stop the tunnel (best-effort)
        kotlinx.coroutines.runBlocking {
            try {
                provider.stop()
            } catch (_: Exception) {
                // Ignore cleanup errors
            }
        }

        // Stop the test server
        testServerThread?.interrupt()
        testServer?.close()
    }

    @Test
    fun `tunnel connects and proxies traffic to local test server`() =
        kotlinx.coroutines.runBlocking {
            // Start a simple HTTP test server on a random local port
            val server = ServerSocket(0)
            testServer = server
            val localPort = server.localPort
            testServerThread =
                Thread {
                    while (!Thread.currentThread().isInterrupted) {
                        try {
                            val socket: Socket = server.accept()
                            handleTestRequest(socket)
                        } catch (_: java.net.SocketException) {
                            break
                        } catch (_: Exception) {
                            // Continue accepting
                        }
                    }
                }.also {
                    it.isDaemon = true
                    it.start()
                }

            // Start the tunnel and wait for it to report Connected status
            val connected = startTunnelWithRetry(localPort)
            val tunnelUrl = connected.endpoints.single().url
            assertTrue(tunnelUrl.startsWith("https://"))
            assertTrue(tunnelUrl.contains(".trycloudflare.com"))
            assertEquals(TunnelProviderType.CLOUDFLARE, connected.providerType)

            // Wait for Cloudflare DNS to propagate the new subdomain record.
            // Without this delay the first lookup may get NXDOMAIN, which the
            // JVM negative-caches, causing all subsequent retries to fail too.
            delay(DNS_PROPAGATION_DELAY_MS)

            // Make an HTTP GET request through the tunnel
            val response = fetchUrlWithRetry(tunnelUrl)
            assertTrue(
                response.contains(EXPECTED_RESPONSE_BODY),
                "Expected response to contain '$EXPECTED_RESPONSE_BODY' but got: $response",
            )

            // Stop the tunnel and verify status returns to Disconnected
            provider.stop()
            assertEquals(TunnelStatus.Disconnected, provider.status.value)
        }

    /**
     * Starts the tunnel and waits for [TunnelStatus.Connected], up to [TUNNEL_CONNECT_ATTEMPTS] times.
     *
     * cloudflared can exit without a quick tunnel (the trycloudflare request failed or was refused), or not
     * report a URL within [TUNNEL_CONNECT_TIMEOUT_MS]. Each failed attempt is printed to stderr (it shows in
     * the test report) and the tunnel is stopped; after the last one the test fails with every reason, or is
     * skipped when every attempt failed because of Cloudflare or DNS ([CloudflareOutage]).
     */
    private suspend fun startTunnelWithRetry(localPort: Int): TunnelStatus.Connected {
        val failures = mutableListOf<String>()
        var outages = 0
        for (attempt in 1..TUNNEL_CONNECT_ATTEMPTS) {
            cloudflaredOutput.clear()
            provider.start(localPort, ServerConfig())
            val status =
                withTimeoutOrNull(TUNNEL_CONNECT_TIMEOUT_MS) {
                    provider.status.first { it is TunnelStatus.Connected || it is TunnelStatus.Error }
                }
            if (status is TunnelStatus.Connected) {
                return status
            }
            val outage = outageOf(status)
            if (outage != null) {
                outages++
            }
            val error =
                (status as? TunnelStatus.Error)?.message
                    ?: "not connected within $TUNNEL_CONNECT_TIMEOUT_MS ms"
            val reason = listOfNotNull(error, outage).joinToString(", ")
            failures += "attempt $attempt: $reason"
            System.err.println("Cloudflare quick tunnel attempt $attempt failed: $reason")
            provider.stop()
            // A fresh provider, so a late write from the stopped attempt cannot reach the next one
            provider = CloudflareTunnelProvider(binaryResolver = binaryResolver)
            if (status is TunnelStatus.Error && attempt < TUNNEL_CONNECT_ATTEMPTS) {
                delay(TUNNEL_RETRY_DELAY_MS)
            }
        }
        val summary = "Tunnel did not connect after $TUNNEL_CONNECT_ATTEMPTS attempts: ${failures.joinToString("; ")}"
        if (outages == TUNNEL_CONNECT_ATTEMPTS) {
            // Cloudflare or DNS failed every attempt, not the app: a skip, so their outage does not fail the build
            abort<Unit>(summary)
        }
        return fail(summary)
    }

    @Test
    fun `token mode passes parent flags before run and run flags after run`() =
        kotlinx.coroutines.runBlocking {
            val status =
                startAndAwaitError(
                    ServerConfig(
                        cloudflareTunnelMode = CloudflareTunnelMode.TOKEN,
                        cloudflareTunnelToken = "INVALID",
                        cloudflareTunnelExtraArgs = "--no-prechecks --edge-ip-version 4",
                        cloudflareTunnelRunArgs = "--protocol http2",
                    ),
                )
            assertFalse(status.message.contains("Incorrect Usage"), "Unexpected usage error: ${status.message}")
        }

    @Test
    fun `token mode reports stdout usage error when parent flag is placed after run`() =
        kotlinx.coroutines.runBlocking {
            val status =
                startAndAwaitError(
                    ServerConfig(
                        cloudflareTunnelMode = CloudflareTunnelMode.TOKEN,
                        cloudflareTunnelToken = "INVALID",
                        cloudflareTunnelRunArgs = "--no-prechecks",
                    ),
                )
            assertTrue(status.message.contains("Incorrect Usage:"), "Unexpected error: ${status.message}")
            assertTrue(status.message.contains("no-prechecks"), "Unexpected error: ${status.message}")
        }

    @Test
    fun `token mode reports stdout usage error when run-only flag is placed before run`() =
        kotlinx.coroutines.runBlocking {
            val status =
                startAndAwaitError(
                    ServerConfig(
                        cloudflareTunnelMode = CloudflareTunnelMode.TOKEN,
                        cloudflareTunnelToken = "INVALID",
                        cloudflareTunnelExtraArgs = "--dns-resolver-addrs 1.1.1.1",
                    ),
                )
            assertTrue(status.message.contains("Incorrect Usage."), "Unexpected error: ${status.message}")
            assertTrue(status.message.contains("dns-resolver-addrs"), "Unexpected error: ${status.message}")
        }

    @Test
    fun `free mode reports stdout usage error for unknown flag`() =
        kotlinx.coroutines.runBlocking {
            val status =
                startAndAwaitError(
                    ServerConfig(
                        cloudflareTunnelMode = CloudflareTunnelMode.FREE,
                        cloudflareTunnelExtraArgs = "--not-a-real-cloudflared-flag",
                    ),
                )
            assertTrue(status.message.contains("Incorrect Usage"), "Unexpected error: ${status.message}")
            assertTrue(status.message.contains("not-a-real-cloudflared-flag"), "Unexpected error: ${status.message}")
        }

    private suspend fun startAndAwaitError(config: ServerConfig): TunnelStatus.Error {
        provider.start(localPort = 8080, config = config)
        val status =
            withTimeoutOrNull(CLI_PARSE_TIMEOUT_MS) {
                provider.status.first { it is TunnelStatus.Error }
            }
        return (status as? TunnelStatus.Error) ?: fail("Expected TunnelStatus.Error, got $status")
    }

    /**
     * The outage ([CloudflareOutage]) the cloudflared output of the failed attempt reports, or null. Once cloudflared
     * exited ([TunnelStatus.Error]) its last lines can still be on their way to the log, so they are awaited for up
     * to [OUTPUT_DRAIN_TIMEOUT_MS].
     */
    private suspend fun outageOf(status: TunnelStatus?): String? =
        CloudflareOutage.reason(cloudflaredOutput.toList())
            ?: if (status is TunnelStatus.Error) {
                withTimeoutOrNull(OUTPUT_DRAIN_TIMEOUT_MS) {
                    var reason: String? = null
                    while (reason == null) {
                        delay(OUTPUT_DRAIN_POLL_MS)
                        reason = CloudflareOutage.reason(cloudflaredOutput.toList())
                    }
                    reason
                }
            } else {
                null
            }

    /**
     * Handles a single HTTP request on the test server.
     *
     * Reads the request (discarding it), then responds with a fixed body.
     * This is a minimal HTTP/1.1 responder — enough for cloudflared to proxy.
     */
    private fun handleTestRequest(socket: Socket) {
        socket.use { s ->
            val reader = s.getInputStream().bufferedReader()
            val writer = PrintWriter(s.getOutputStream(), true)

            // Read the request line and headers (discard them)
            var line: String? = reader.readLine()
            while (line != null && line.isNotEmpty()) {
                line = reader.readLine()
            }

            // Send an HTTP response
            val body = EXPECTED_RESPONSE_BODY
            writer.print("HTTP/1.1 200 OK\r\n")
            writer.print("Content-Type: text/plain\r\n")
            writer.print("Content-Length: ${body.length}\r\n")
            writer.print("Connection: close\r\n")
            writer.print("\r\n")
            writer.print(body)
            writer.flush()
        }
    }

    /**
     * Fetches a URL with retries.
     *
     * Cloudflare Quick Tunnels can take a moment to become fully routable
     * after the URL is reported. While the edge is still wiring up the route
     * it returns transient errors — 404 (route/DNS not propagated yet) and the
     * whole 5xx range (Bad Gateway plus Cloudflare Argo error 1033 → HTTP 530
     * and edge errors 520–527). Retries handle all of these. When every attempt failed because the DNS name of the
     * tunnel did not resolve, Cloudflare never published it, so the test is skipped instead of failed.
     */
    private fun fetchUrlWithRetry(url: String): String {
        var lastException: Exception? = null
        var dnsFailures = 0
        repeat(FETCH_MAX_RETRIES) { attempt ->
            try {
                val connection = URI(url).toURL().openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = FETCH_CONNECT_TIMEOUT_MS
                connection.readTimeout = FETCH_READ_TIMEOUT_MS
                connection.requestMethod = "GET"

                val responseCode = connection.responseCode
                if (responseCode == HTTP_OK) {
                    return connection.inputStream.bufferedReader().readText()
                }

                // Retry while the tunnel is not yet fully routed
                if (responseCode == HTTP_NOT_FOUND || responseCode in HTTP_SERVER_ERROR_RANGE) {
                    Thread.sleep(FETCH_RETRY_DELAY_MS * (attempt + 1))
                    return@repeat
                }

                fail<String>("Unexpected HTTP response code: $responseCode")
            } catch (e: Exception) {
                lastException = e
                if (e is UnknownHostException) {
                    dnsFailures++
                }
                Thread.sleep(FETCH_RETRY_DELAY_MS * (attempt + 1))
            }
        }
        val summary = "Failed to fetch tunnel URL after $FETCH_MAX_RETRIES attempts: ${lastException?.message}"
        if (dnsFailures == FETCH_MAX_RETRIES) {
            abort<Unit>("$summary (the DNS name of the tunnel never resolved)")
        }
        fail<String>(summary)
        // Unreachable but satisfies the compiler
        return ""
    }

    companion object {
        private const val EXPECTED_RESPONSE_BODY = "tunnel-test-ok"
        private const val FETCH_MAX_RETRIES = 5
        private const val FETCH_CONNECT_TIMEOUT_MS = 10_000
        private const val FETCH_READ_TIMEOUT_MS = 10_000
        private const val FETCH_RETRY_DELAY_MS = 2_000L
        private const val HTTP_OK = 200
        private const val HTTP_NOT_FOUND = 404
        private val HTTP_SERVER_ERROR_RANGE = 500..599

        /** The cloudflared output of the current attempt, read for an outage ([CloudflareOutage]). */
        private val cloudflaredOutput = ConcurrentLinkedQueue<String>()

        @JvmStatic
        @BeforeAll
        fun mockAndroidLog() {
            mockkStatic(Log::class)
            // cloudflared's output goes to Log.d: print it so a failed run shows why in the test report
            every { Log.d(any(), any()) } answers {
                System.err.println("${firstArg<String>()}: ${secondArg<String>()}")
                cloudflaredOutput += secondArg<String>()
                0
            }
            every { Log.i(any(), any()) } returns 0
            every { Log.w(any(), any<String>()) } returns 0
            every { Log.w(any(), any<String>(), any()) } returns 0
            every { Log.e(any(), any()) } returns 0
            every { Log.e(any(), any(), any()) } returns 0
        }

        @JvmStatic
        @AfterAll
        fun unmockAndroidLog() {
            unmockkStatic(Log::class)
        }
    }
}

/** Timeout for each test (seconds): every connect attempt, the DNS wait and the fetch retries. */
private const val TUNNEL_TEST_TIMEOUT_SECONDS = 360L

/** Times the tunnel is started before the test fails. */
private const val TUNNEL_CONNECT_ATTEMPTS = 3

/** Timeout waiting for each tunnel start to connect (milliseconds). */
private const val TUNNEL_CONNECT_TIMEOUT_MS = 60_000L

/** Timeout waiting for cloudflared CLI argument parsing to exit with an error (milliseconds). */
private const val CLI_PARSE_TIMEOUT_MS = 15_000L

/** Wait before starting again after cloudflared exited without a quick tunnel (milliseconds). */
private const val TUNNEL_RETRY_DELAY_MS = 20_000L

/** Longest wait for the last lines of cloudflared to reach the log once it exited (milliseconds). */
private const val OUTPUT_DRAIN_TIMEOUT_MS = 2_000L

/** Interval between the checks of the cloudflared output while waiting for its last lines (milliseconds). */
private const val OUTPUT_DRAIN_POLL_MS = 100L

/** Delay before first HTTP fetch to allow Cloudflare DNS propagation (milliseconds). */
private const val DNS_PROPAGATION_DELAY_MS = 30_000L

/**
 * Resolves the cloudflared binary from the host system's PATH.
 *
 * Used in JVM integration tests where the Android-specific
 * [com.danielealbano.androidremotecontrolmcp.services.tunnel.AndroidCloudflareBinaryResolver]
 * cannot be used.
 */
class HostCloudflareBinaryResolver : CloudflaredBinaryResolver {
    override fun resolve(): String? =
        try {
            val result = ProcessBuilder("which", "cloudflared").start()
            val path =
                result.inputStream
                    .bufferedReader()
                    .readText()
                    .trim()
            if (result.waitFor() == 0 && path.isNotEmpty()) path else null
        } catch (_: Exception) {
            null
        }
}
