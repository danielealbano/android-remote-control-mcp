package com.danielealbano.androidremotecontrolmcp.integration

import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.STOPPING_AFTER_INACTIVITY_MESSAGE
import com.danielealbano.androidremotecontrolmcp.testutil.RecordingServerActivity
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** What counts as use of the server, which keeps the auto-stop after inactivity from stopping it. */
@DisplayName("Server activity over MCP HTTP")
class ServerActivityIntegrationTest {
    private val activity = RecordingServerActivity()
    private val deps = McpIntegrationTestHelper.createMockDependencies().copy(serverActivity = activity)

    @BeforeEach
    fun setUp() = McpIntegrationTestHelper.mockAndroidLog()

    @AfterEach
    fun tearDown() = McpIntegrationTestHelper.unmockAndroidLog()

    private suspend fun ApplicationTestBuilder.postMcp(
        body: String,
        token: String = McpIntegrationTestHelper.TEST_BEARER_TOKEN,
    ): HttpResponse =
        client.post("/mcp") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    @Test
    fun `a tool call is use for as long as it runs`() =
        runTest {
            var openDuringCall = 0
            coEvery { deps.actionExecutor.tap(500f, 800f) } coAnswers {
                openDuringCall = activity.open
                Result.success(Unit)
            }

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_tap", arguments = mapOf("x" to 500, "y" to 800))

                assertNotEquals(true, result.isError)
                assertEquals(1, openDuringCall)
                assertEquals(1, activity.begun)
                assertEquals(0, activity.open)
            }
        }

    @Test
    fun `tool calls with wrong parameters, to unknown tools and to disabled tools are use too`() =
        runTest {
            val perms = ToolPermissionsConfig(disabledTools = setOf("press_home"))

            McpIntegrationTestHelper.withTestApplication(deps, perms = perms) { client, _ ->
                assertEquals(true, client.callTool("android_tap", mapOf("x" to "nope")).isError)
                assertEquals(1, activity.begun)
                assertEquals(true, client.callTool("android_no_such_tool", emptyMap()).isError)
                assertEquals(2, activity.begun)
                assertEquals(true, client.callTool("android_press_home", emptyMap()).isError)
                assertEquals(3, activity.begun)
                assertEquals(0, activity.open)
            }
        }

    @Test
    fun `tool calls whose parameters cannot be decoded are use too, and answered as before`() =
        runTest {
            McpIntegrationTestHelper.withRawTestApplication(deps) { _ ->
                listOf(
                    """{"name":"android_tap","arguments":"{\"x\":10,\"y\":20}"}""",
                    """{"name":"android_tap","arguments":[10,20]}""",
                    """{"arguments":{}}""",
                ).forEachIndexed { index, params ->
                    val answer =
                        postMcp("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":$params}""").bodyAsText()

                    assertTrue(answer.contains("-32602"), answer)
                    assertEquals(index + 1, activity.begun)
                    assertEquals(0, activity.open)
                }
            }
        }

    @Test
    fun `a method the server does not have is no use, and answered as before`() =
        runTest {
            McpIntegrationTestHelper.withRawTestApplication(deps) { _ ->
                val answer = postMcp("""{"jsonrpc":"2.0","id":1,"method":"resources/list"}""").bodyAsText()

                assertTrue(answer.contains("-32601"), answer)
                assertTrue(answer.contains("Server does not support resources/list"), answer)
                assertEquals(0, activity.begun)
            }
        }

    @Test
    fun `connecting, listing the tools and a ping are not use`() =
        runTest {
            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                client.listTools()
                client.ping()

                assertEquals(0, activity.begun)
            }
        }

    @Test
    fun `a tool call that fails the authentication is not use`() =
        runTest {
            McpIntegrationTestHelper.withRawTestApplication(deps) { _ ->
                assertEquals(HttpStatusCode.Unauthorized, postMcp(TAP, token = "wrong").status)
                assertEquals(0, activity.begun)

                assertEquals(HttpStatusCode.OK, postMcp(TAP).status)
                assertEquals(1, activity.begun)
            }
        }

    @Test
    fun `a cancelled tool call stops being use`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            coEvery { deps.actionExecutor.tap(any(), any()) } coAnswers {
                started.complete(Unit)
                awaitCancellation()
            }

            McpIntegrationTestHelper.withRawTestApplication(deps) { _ ->
                coroutineScope {
                    val call = async { postMcp(TAP) }
                    started.await()
                    assertEquals(1, activity.open)

                    postMcp(
                        """{"jsonrpc":"2.0","method":"notifications/cancelled","params":{"requestId":7}}""",
                    )
                    call.await()

                    assertEquals(0, activity.open)
                    call.cancelAndJoin()
                }
            }
        }

    @Test
    fun `a tool call to a server that is stopping unused is refused and never runs`() =
        runTest {
            val stopping = deps.copy(serverActivity = RecordingServerActivity(refusing = true))

            McpIntegrationTestHelper.withTestApplication(stopping) { client, _ ->
                val result = client.callTool(name = "android_tap", arguments = mapOf("x" to 500, "y" to 800))

                assertEquals(true, result.isError)
                assertEquals(STOPPING_AFTER_INACTIVITY_MESSAGE, (result.content.single() as TextContent).text)
                coVerify(exactly = 0) { deps.actionExecutor.tap(any(), any()) }
            }
        }

    private companion object {
        const val TAP =
            """{"jsonrpc":"2.0","id":7,"method":"tools/call",""" +
                """"params":{"name":"android_tap","arguments":{"x":10,"y":20}}}"""
    }
}
