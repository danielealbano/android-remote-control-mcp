package com.danielealbano.androidremotecontrolmcp.services.channel

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelConnectionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEvent
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerLogRepository
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Dns
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@DisplayName("EventDispatcherImpl")
class EventDispatcherImplTest {
    private val testEvent =
        ChannelEvent(
            type = "notification",
            timestamp = "2026-04-08T12:00:00Z",
            data =
                buildJsonObject {
                    put("test", "data")
                },
        )

    @Nested
    @DisplayName("initial state")
    inner class InitialState {
        @Test
        fun `status starts as Idle`() {
            val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
            assertEquals(ChannelConnectionStatus.Idle, dispatcher.connectionStatus.value)
        }
    }

    @Nested
    @DisplayName("dispatch lifecycle")
    inner class DispatchLifecycle {
        @Test
        fun `dispatch before start returns failure`() =
            runTest {
                val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                val result = dispatcher.dispatch(testEvent)
                assertTrue(result.isFailure)
                assertTrue(result.exceptionOrNull() is IllegalStateException)
            }

        @Test
        fun `dispatch after stop returns failure`() =
            runTest {
                val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                dispatcher.start("http://localhost:9090", "test-token")
                dispatcher.stop()
                val result = dispatcher.dispatch(testEvent)
                assertTrue(result.isFailure)
                assertTrue(result.exceptionOrNull() is IllegalStateException)
            }

        @Test
        fun `stop resets status to Idle`() {
            val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
            dispatcher.start("http://localhost:9090", "test-token")
            dispatcher.stop()
            assertEquals(ChannelConnectionStatus.Idle, dispatcher.connectionStatus.value)
        }
    }

    @Nested
    @DisplayName("dispatch with server")
    inner class DispatchWithServer {
        @Test
        fun `dispatch sends POST with correct headers and body`() =
            runTest {
                val receivedAuth = AtomicReference<String?>(null)
                val receivedContentType = AtomicReference<String?>(null)
                val receivedBody = AtomicReference<String?>(null)

                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                receivedAuth.set(call.request.header("Authorization"))
                                receivedContentType.set(call.request.header("Content-Type"))
                                receivedBody.set(call.receiveText())
                                call.respond(HttpStatusCode.OK, """{"status":"ok"}""")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                    dispatcher.start("http://localhost:$port", "my-secret-token")
                    val result = dispatcher.dispatch(testEvent)

                    assertTrue(result.isSuccess)
                    assertEquals("Bearer my-secret-token", receivedAuth.get())
                    assertNotNull(receivedContentType.get())
                    assertTrue(receivedContentType.get()!!.contains("application/json"))

                    val body = receivedBody.get()
                    assertNotNull(body)
                    val parsed = Json.decodeFromString<ChannelEvent>(body!!)
                    assertEquals("notification", parsed.type)
                    assertEquals("2026-04-08T12:00:00Z", parsed.timestamp)

                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `dispatch with empty auth token sends no Authorization header`() =
            runTest {
                val receivedAuth = AtomicReference<String?>(null)

                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                receivedAuth.set(call.request.header("Authorization"))
                                call.respond(HttpStatusCode.OK, """{"status":"ok"}""")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                    dispatcher.start("http://localhost:$port", "")
                    val result = dispatcher.dispatch(testEvent)

                    assertTrue(result.isSuccess)
                    assertEquals(null, receivedAuth.get())

                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `dispatch updates status to Active on success`() =
            runTest {
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                call.respond(HttpStatusCode.OK, """{"status":"ok"}""")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                    dispatcher.start("http://localhost:$port", "token")
                    dispatcher.dispatch(testEvent)

                    assertEquals(ChannelConnectionStatus.Active, dispatcher.connectionStatus.value)
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `dispatch updates status to Error on HTTP error`() =
            runTest {
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                call.respond(HttpStatusCode.InternalServerError, "error")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                    dispatcher.start("http://localhost:$port", "token")
                    val result = dispatcher.dispatch(testEvent)

                    assertTrue(result.isFailure)
                    assertTrue(dispatcher.connectionStatus.value is ChannelConnectionStatus.Error)
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `dispatch updates status to Error on network failure`() =
            runTest {
                val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                dispatcher.start("http://localhost:1", "test-token")
                val result = dispatcher.dispatch(testEvent)
                assertTrue(result.isFailure)
                assertTrue(dispatcher.connectionStatus.value is ChannelConnectionStatus.Error)
            }
    }

    @Nested
    @DisplayName("health check")
    inner class HealthCheck {
        @Test
        fun `healthCheck before start returns failure`() =
            runTest {
                val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                val result = dispatcher.healthCheck()
                assertTrue(result.isFailure)
                assertTrue(result.exceptionOrNull() is IllegalStateException)
            }

        @Test
        fun `healthCheck updates status to Active on success`() =
            runTest {
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            get("/health") {
                                call.respond(HttpStatusCode.OK, """{"status":"ok"}""")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                    dispatcher.start("http://localhost:$port", "token")
                    val result = dispatcher.healthCheck()

                    assertTrue(result.isSuccess)
                    assertEquals(ChannelConnectionStatus.Active, dispatcher.connectionStatus.value)
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `a failed health check is the app's own text, with the status code as is`() =
            runTest {
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            get("/health") {
                                call.respond(HttpStatusCode.ServiceUnavailable, "down")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val log = RecordingServerLogRepository()
                    val dispatcher = EventDispatcherImpl(log)
                    dispatcher.start("http://localhost:$port", "token")
                    dispatcher.healthCheck()

                    assertEquals(
                        ChannelConnectionStatus.Error(
                            "Health check failed: HTTP 503",
                            uiText(R.string.channel_error_health_check, "503"),
                        ),
                        dispatcher.connectionStatus.value,
                    )
                    assertEquals(
                        listOf("Event channel error: Health check failed: HTTP 503"),
                        log.ofType(ServerLogEntry.Type.CHANNEL).map { it.message },
                    )
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `a failure that says nothing is the app's own text, any other error is shown as received`() =
            runTest {
                val log = RecordingServerLogRepository()
                val dispatcher = EventDispatcherImpl(log)
                dispatcher.dns = Dns { throw UnknownHostException() }
                dispatcher.start("http://endpoint.test:9090", "token")

                dispatcher.dispatch(testEvent)
                val dispatchStatus = dispatcher.connectionStatus.value
                dispatcher.healthCheck()
                val healthStatus = dispatcher.connectionStatus.value
                dispatcher.stop()
                dispatcher.dns = Dns { throw UnknownHostException("endpoint.test: no address") }
                dispatcher.start("http://endpoint.test:9090", "token")
                dispatcher.healthCheck()
                val namedStatus = dispatcher.connectionStatus.value
                dispatcher.stop()

                assertEquals(
                    ChannelConnectionStatus.Error("Unknown error", uiText(R.string.channel_error_unknown)),
                    dispatchStatus,
                )
                assertEquals(
                    ChannelConnectionStatus.Error("Unreachable", uiText(R.string.channel_error_unreachable)),
                    healthStatus,
                )
                assertEquals(
                    ChannelConnectionStatus.Error(
                        "endpoint.test: no address",
                        textAsReceived("endpoint.test: no address"),
                    ),
                    namedStatus,
                )
                assertEquals(
                    listOf(
                        "Event channel error: Unknown error",
                        "Event channel error: Unreachable",
                        "Event channel error: endpoint.test: no address",
                    ),
                    log.ofType(ServerLogEntry.Type.CHANNEL).map { it.message },
                )
            }

        @Test
        fun `healthCheck updates status to Error on failure`() =
            runTest {
                val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                dispatcher.start("http://localhost:1", "token")
                val result = dispatcher.healthCheck()

                assertTrue(result.isFailure)
                assertTrue(dispatcher.connectionStatus.value is ChannelConnectionStatus.Error)
            }
    }

    @Nested
    @DisplayName("channel logging")
    inner class ChannelLogging {
        @Test
        fun `dispatch failure logs channel error once`() =
            runTest {
                val serverLog = RecordingServerLogRepository()
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") { call.respond(HttpStatusCode.InternalServerError, "err") }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port
                try {
                    val dispatcher = EventDispatcherImpl(serverLog)
                    dispatcher.start("http://localhost:$port", "token")
                    dispatcher.dispatch(testEvent)
                    dispatcher.dispatch(testEvent)

                    val errors = serverLog.ofType(ServerLogEntry.Type.CHANNEL)
                    assertEquals(1, errors.size)
                    assertTrue(errors.first().message.contains("Event channel error"))
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `different error message logs again`() =
            runTest {
                val serverLog = RecordingServerLogRepository()
                val calls = AtomicInteger(0)
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                val status =
                                    if (calls.getAndIncrement() == 0) {
                                        HttpStatusCode.InternalServerError
                                    } else {
                                        HttpStatusCode.ServiceUnavailable
                                    }
                                call.respond(status, "err")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port
                try {
                    val dispatcher = EventDispatcherImpl(serverLog)
                    dispatcher.start("http://localhost:$port", "token")
                    dispatcher.dispatch(testEvent)
                    dispatcher.dispatch(testEvent)

                    assertEquals(2, serverLog.ofType(ServerLogEntry.Type.CHANNEL).size)
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `recovery after error logs recovered`() =
            runTest {
                val serverLog = RecordingServerLogRepository()
                val calls = AtomicInteger(0)
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                if (calls.getAndIncrement() == 0) {
                                    call.respond(HttpStatusCode.InternalServerError, "err")
                                } else {
                                    call.respond(HttpStatusCode.OK, """{"status":"ok"}""")
                                }
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port
                try {
                    val dispatcher = EventDispatcherImpl(serverLog)
                    dispatcher.start("http://localhost:$port", "token")
                    dispatcher.dispatch(testEvent)
                    dispatcher.dispatch(testEvent)

                    val entries = serverLog.ofType(ServerLogEntry.Type.CHANNEL)
                    assertTrue(entries.any { it.message == "Event channel recovered" })
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `idle transitions log nothing`() =
            runTest {
                val serverLog = RecordingServerLogRepository()
                val dispatcher = EventDispatcherImpl(serverLog)
                dispatcher.start("http://localhost:9090", "token")
                dispatcher.stop()

                assertTrue(serverLog.ofType(ServerLogEntry.Type.CHANNEL).isEmpty())
            }
    }

    @Nested
    @DisplayName("localhost resolution")
    inner class LocalhostResolution {
        // The system resolver while the phone has no default network
        private val looked = mutableListOf<String>()
        private val failing = Dns { hostname -> throw UnknownHostException(hostname.also { looked += it }) }

        @Test
        fun `the dispatcher resolves through LoopbackDns`() {
            assertTrue(EventDispatcherImpl(RecordingServerLogRepository()).dns is LoopbackDns)
        }

        @Test
        fun `localhost is 127_0_0_1 without the system resolver, whatever its case`() {
            val dns = LoopbackDns(failing)

            assertEquals(listOf("127.0.0.1"), dns.lookup("localhost").map { it.hostAddress })
            assertEquals(listOf("127.0.0.1"), dns.lookup("LocalHost").map { it.hostAddress })
            assertTrue(looked.isEmpty())
        }

        @Test
        fun `every other host name goes to the system resolver`() {
            val address = InetAddress.getByAddress("example.test", byteArrayOf(10, 0, 0, 7))
            val dns = LoopbackDns { hostname -> listOf(address).also { looked += hostname } }

            assertEquals(listOf(address), dns.lookup("example.test"))
            assertEquals(listOf("example.test"), looked)
        }

        @Test
        fun `dispatch reaches a localhost endpoint while the system resolver fails`() =
            runTest {
                val server =
                    embeddedServer(Netty, port = 0) {
                        routing {
                            post("/event") {
                                call.respond(HttpStatusCode.OK, """{"status":"ok"}""")
                            }
                        }
                    }
                server.start(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port

                try {
                    val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                    dispatcher.dns = LoopbackDns(failing)
                    dispatcher.start("http://localhost:$port", "token")

                    assertTrue(dispatcher.dispatch(testEvent).isSuccess)
                    assertTrue(looked.isEmpty())
                    dispatcher.stop()
                } finally {
                    server.stop(0, 0)
                }
            }

        @Test
        fun `dispatch resolves another host name through the system resolver`() =
            runTest {
                val dispatcher = EventDispatcherImpl(RecordingServerLogRepository())
                dispatcher.dns = LoopbackDns(failing)
                dispatcher.start("http://endpoint.test:9090", "token")

                assertTrue(dispatcher.dispatch(testEvent).isFailure)
                assertEquals(listOf("endpoint.test"), looked)
                dispatcher.stop()
            }
    }
}
