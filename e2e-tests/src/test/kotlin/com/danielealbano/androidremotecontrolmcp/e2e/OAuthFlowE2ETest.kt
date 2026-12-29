package com.danielealbano.androidremotecontrolmcp.e2e

import com.danielealbano.androidremotecontrolmcp.e2e.OAuthE2EVectors.APPROVAL_ID_REGEX
import com.danielealbano.androidremotecontrolmcp.e2e.OAuthE2EVectors.CHALLENGE
import com.danielealbano.androidremotecontrolmcp.e2e.OAuthE2EVectors.CODE_REGEX
import com.danielealbano.androidremotecontrolmcp.e2e.OAuthE2EVectors.VERIFIER
import com.danielealbano.androidremotecontrolmcp.e2e.OAuthE2EVectors.issOf
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/**
 * E2E test: full self-contained OAuth 2.1 flow against the app running in the redroid container.
 *
 * Acts as the OAuth client over the container's forwarded HTTP port: DCR → authorize → (debug) approve
 * → token → connect the MCP SDK client with the issued access token → call a basic tool. Because the
 * test is its own client over plain HTTP and never follows the final redirect, an `http://localhost/callback`
 * redirect from the allowlist is fine (no tunnel needed), and so are ChatGPT's callback and Gemini's six relay
 * callbacks; the device checks them against the allowlist with its own `java.net.URI`.
 *
 * Container assumptions: the shared container must have OAuth enabled and the server (re)started so the
 * new auth model is live — driven via [AndroidContainerSetup.configureOAuthEnabled] + a server restart.
 * Requires rootful Podman on the host.
 *
 * This also exercises java-jwt + jackson on-device (covering the transitive-dependency runtime risk).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OAuthFlowE2ETest {
    private val mcpUrl = SharedAndroidContainer.mcpServerUrl
    private val base = mcpUrl.removeSuffix("/mcp")

    /**
     * The flows end with a screen tool, which needs the accessibility service, and Android turns that off when a class
     * that ran before force-stops the app.
     */
    @BeforeAll
    fun ensureAccessibility() {
        SharedAndroidContainer.ensureAccessibilityService()
    }

    @Test
    fun `full OAuth flow issues a token that authorizes a tool call`() {
        runFlow(redirectUris = listOf(REDIRECT), redirectUri = REDIRECT, clientName = "E2E")
    }

    @Test
    fun `ChatGPT connector registration and callback complete the OAuth flow`() {
        runFlow(redirectUris = listOf(CHATGPT_REDIRECT), redirectUri = CHATGPT_REDIRECT, clientName = "ChatGPT")
    }

    @Test
    fun `ChatGPT callbacks with a port or dot segments are refused at registration`() {
        waitForHealth()
        listOf(
            "https://chatgpt.com:443/connector/oauth/-BSmWqXatII2",
            "https://chatgpt.com/connector/oauth/../../evil",
        ).forEach { uri ->
            val (status, body) =
                httpPost(
                    "$base/register",
                    """{"redirect_uris":["$uri"],"token_endpoint_auth_method":"none"}""",
                    "application/json",
                )
            assertEquals(HttpURLConnection.HTTP_BAD_REQUEST, status, "$uri: $body")
            assertTrue(body.contains("invalid_redirect_uri"), "$uri: $body")
        }
    }

    @Test
    fun `Gemini connector registration and callback complete the OAuth flow`() {
        runFlow(redirectUris = GEMINI_CALLBACKS, redirectUri = GEMINI_REDIRECT, clientName = "Google")
    }

    /**
     * No registration: the device downloads Claude Code's real Client ID Metadata Document from claude.ai (the
     * container needs internet) and accepts the loopback redirect on a port the document does not list.
     */
    @Test
    fun `Claude Code's real metadata document completes the OAuth flow without registration`() {
        waitForHealth()
        authorizeAndCallTool(
            CLAUDE_CODE_DOCUMENT,
            CLAUDE_CODE_REDIRECT,
            authorizeHint = "the device must download $CLAUDE_CODE_DOCUMENT: does the container reach the internet?",
        )
    }

    @Test
    fun `a metadata document URL outside the supported apps is refused without a redirect`() {
        waitForHealth()
        val (status, body) =
            httpGet(
                "$base/authorize?response_type=code&client_id=${enc("https://evil.example/client.json")}" +
                    "&redirect_uri=${enc(CLAUDE_CODE_REDIRECT)}&code_challenge=${enc(CHALLENGE)}" +
                    "&code_challenge_method=S256&state=xyz&scope=mcp",
            )
        assertEquals(HttpURLConnection.HTTP_BAD_REQUEST, status, body)
        assertTrue(body.contains("Invalid client_id or redirect_uri."), body)
    }

    @Test
    fun `with auto-start on app open on, closing the connection approval screen of a stopped server starts nothing`() {
        waitForHealth()
        // The approval notification needs the permission; granting it, unlike revoking it, keeps the app running
        ShellE2E.grantNotifications()
        AppScreensE2E.setAutoStartOnAppOpen(true)
        try {
            // Here opening the app does start a stopped server, so the check below can fail
            openApp()
            AppScreensE2E.stopServerInPlace()
            AndroidContainerSetup.execAdb("shell", "input", "keyevent", "KEYCODE_HOME")
            AppScreensE2E.awaitMainScreenState(AppScreensE2E.STOPPED)
            openApp()
            waitForHealth()

            // A pending connection request, whose approval screen opens over the main screen
            val clientId = register(listOf(REDIRECT), "E2E auto-start on app open")
            val (status, body) =
                httpGet(
                    "$base/authorize?response_type=code&client_id=${enc(clientId)}&redirect_uri=${enc(REDIRECT)}" +
                        "&code_challenge=${enc(CHALLENGE)}&code_challenge_method=S256&state=xyz&scope=mcp",
                )
            assertEquals(HttpURLConnection.HTTP_OK, status, "authorize failed: $body")
            DeviceUiE2E.expandNotifications()
            DeviceUiE2E.tapWhenVisible(APPROVAL_NOTIFICATION_TITLE)
            AppScreensE2E.awaitMainScreenState(AppScreensE2E.STOPPED)

            AppScreensE2E.stopServerInPlace()
            closeApprovalScreen()
            Thread.sleep(AppScreensE2E.SETTLE_MS)

            assertFalse(AppScreensE2E.isUp(), "going back from the approval screen is no opening of the app")
        } finally {
            AppScreensE2E.setAutoStartOnAppOpen(false)
            StorageE2E.restartServerAndRefreshClient()
        }
    }

    private fun openApp() {
        AndroidContainerSetup.execAdb("shell", "am", "start", "-W", "-n", AndroidContainerSetup.MAIN_COMPONENT)
    }

    /** Back to the main screen: the approval screen may close by itself once the server stops, or need Back. */
    private fun closeApprovalScreen() {
        val deadline = System.currentTimeMillis() + APPROVAL_CLOSE_WAIT_MS
        while (AppScreensE2E.mainScreenState() != AppScreensE2E.RESUMED && System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_MS)
        }
        if (AppScreensE2E.mainScreenState() != AppScreensE2E.RESUMED) {
            AndroidContainerSetup.execAdb("shell", "input", "keyevent", "KEYCODE_BACK")
        }
        AppScreensE2E.awaitMainScreenState(AppScreensE2E.RESUMED)
    }

    private fun runFlow(
        redirectUris: List<String>,
        redirectUri: String,
        clientName: String,
    ) {
        // OAuth is enabled by default, so the container's server already mounts the OAuth endpoints.
        waitForHealth()
        authorizeAndCallTool(register(redirectUris, clientName), redirectUri)
    }

    /** Dynamic Client Registration of [clientName] with [redirectUris]; returns the client id. */
    private fun register(
        redirectUris: List<String>,
        clientName: String,
    ): String {
        val (regStatus, regBody) =
            httpPost(
                "$base/register",
                """{"redirect_uris":[${redirectUris.joinToString(",") { "\"$it\"" }}],""" +
                    """"token_endpoint_auth_method":"none",""" +
                    """"grant_types":["authorization_code","refresh_token"],"response_types":["code"],""" +
                    """"scope":"mcp","client_name":"$clientName","application_type":"web"}""",
                "application/json",
            )
        assertEquals(HttpURLConnection.HTTP_CREATED, regStatus, "register failed: $regBody")
        val registered = Json.parseToJsonElement(regBody).jsonObject
        assertEquals(redirectUris, registered["redirect_uris"]!!.jsonArray.map { it.jsonPrimitive.content })
        return registered["client_id"]!!.jsonPrimitive.content
    }

    /**
     * Authorizes [clientId] on [redirectUri], approves on the device, redeems the code and calls a tool. A refused
     * authorize request fails with [authorizeHint] in its message.
     */
    private fun authorizeAndCallTool(
        clientId: String,
        redirectUri: String,
        authorizeHint: String = "",
    ) {
        val issuer = metadataIssuer()

        // 1. Authorize (creates a pending approval). Parse the approval id from the consent page JS.
        // The optional `resource` param is omitted so the server defaults it to its own request-derived
        // canonical resource (avoids host/port ambiguity through the container port-forward); the token
        // aud and the /mcp check then use the SAME server-side derivation.
        val authorizeUrl =
            "$base/authorize?response_type=code&client_id=${enc(clientId)}&redirect_uri=${enc(redirectUri)}" +
                "&code_challenge=${enc(CHALLENGE)}&code_challenge_method=S256&state=xyz&scope=mcp"
        val (authStatus, authBody) = httpGet(authorizeUrl)
        val hint = authorizeHint.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        assertEquals(HttpURLConnection.HTTP_OK, authStatus, "authorize failed$hint: $authBody")
        val approvalId = APPROVAL_ID_REGEX.find(authBody)?.groupValues?.get(1)
        assertNotNull(approvalId, "could not parse approval id from consent page")

        // 2. Approve on-device (debug-only receiver).
        AndroidContainerSetup.approvePendingOAuth()

        // 3. Poll /authorize/status until approved, extract the code.
        val code = pollForCode(approvalId!!, issuer)
        assertNotNull(code, "did not receive an authorization code after approval")

        // 4. Exchange the code for tokens.
        val (tokenStatus, tokenBody) =
            httpPostForm(
                "$base/token",
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code!!,
                    "redirect_uri" to redirectUri,
                    "client_id" to clientId,
                    "code_verifier" to VERIFIER,
                ),
            )
        assertEquals(HttpURLConnection.HTTP_OK, tokenStatus, "token failed: $tokenBody")
        val accessToken =
            Json
                .parseToJsonElement(tokenBody)
                .jsonObject["access_token"]!!
                .jsonPrimitive.content

        // 5. Connect the MCP client with the issued access token and call a basic tool.
        val client = McpClient(mcpUrl, accessToken)
        runBlocking {
            client.connect()
            try {
                val result = client.callTool("${AndroidContainerSetup.TOOL_NAME_PREFIX}get_screen_state")
                assertNotEquals(
                    true,
                    result.isError,
                    "tool call failed: ${(result.content.firstOrNull() as? TextContent)?.text}",
                )
                assertTrue(result.content.isNotEmpty(), "tool returned no content")
            } finally {
                client.close()
            }
        }
    }

    private fun waitForHealth() {
        val deadline = System.currentTimeMillis() + STATUS_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val (status, _) = runCatching { httpGet("$base/health") }.getOrDefault(-1 to "")
            if (status == HttpURLConnection.HTTP_OK) return
            Thread.sleep(1_000)
        }
    }

    /** The metadata `issuer`, after checking the metadata advertises RFC 9207 issuer identification and CIMD. */
    private fun metadataIssuer(): String {
        val (status, body) = httpGet("$base/.well-known/oauth-authorization-server")
        assertEquals(HttpURLConnection.HTTP_OK, status, body)
        val metadata = Json.parseToJsonElement(body).jsonObject
        assertEquals(JsonPrimitive(true), metadata["authorization_response_iss_parameter_supported"])
        assertEquals(JsonPrimitive(true), metadata["client_id_metadata_document_supported"])
        return metadata["issuer"]!!.jsonPrimitive.content
    }

    /** The code of the approved redirect, after checking the redirect carries `iss` = [issuer] (RFC 9207). */
    private fun pollForCode(
        approvalId: String,
        issuer: String,
    ): String? {
        val deadline = System.currentTimeMillis() + STATUS_TIMEOUT_MS
        var settled: JsonObject? = null
        while (settled == null && System.currentTimeMillis() < deadline) {
            settled = settledApprovalStatus(approvalId)
            if (settled == null) Thread.sleep(1_000)
        }
        val approved = settled?.takeIf { it["state"]?.jsonPrimitive?.content == "approved" } ?: return null
        val redirect = approved["redirect"]!!.jsonPrimitive.content
        assertEquals(issuer, issOf(redirect), redirect)
        return CODE_REGEX.find(redirect)?.groupValues?.get(1)
    }

    /**
     * The approval status once it is approved, denied or expired; null while it is pending or the status endpoint
     * answers a non-200 status. A request that throws propagates.
     */
    private fun settledApprovalStatus(approvalId: String): JsonObject? {
        val (status, body) = httpGet("$base/authorize/status?id=${enc(approvalId)}")
        if (status != HttpURLConnection.HTTP_OK) return null
        return Json.parseToJsonElement(body).jsonObject.takeIf { it["state"]?.jsonPrimitive?.content in SETTLED_STATES }
    }

    private fun httpGet(urlStr: String): Pair<Int, String> {
        val conn =
            (URI(urlStr).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
            }
        return conn.use()
    }

    private fun httpPost(
        urlStr: String,
        body: String,
        contentType: String,
    ): Pair<Int, String> {
        val conn =
            (URI(urlStr).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Content-Type", contentType)
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
            }
        OutputStreamWriter(conn.outputStream).use { it.write(body) }
        return conn.use()
    }

    private fun httpPostForm(
        urlStr: String,
        form: Map<String, String>,
    ): Pair<Int, String> {
        val encoded = form.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        return httpPost(urlStr, encoded, "application/x-www-form-urlencoded")
    }

    private fun HttpURLConnection.use(): Pair<Int, String> =
        try {
            val status = responseCode
            val stream = if (status in 200..299) inputStream else errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            status to text
        } finally {
            disconnect()
        }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val REDIRECT = "http://localhost/callback"
        const val APPROVAL_NOTIFICATION_TITLE = "Connection request pending"
        const val APPROVAL_CLOSE_WAIT_MS = 5_000L
        const val POLL_MS = 500L

        // Claude Code's real document lists `http://localhost/callback` without a port; it listens on another one.
        const val CLAUDE_CODE_DOCUMENT = "https://claude.ai/oauth/claude-code-client-metadata"
        const val CLAUDE_CODE_REDIRECT = "http://localhost:53682/callback"

        // The redirect URI ChatGPT registered on a real device.
        const val CHATGPT_REDIRECT = "https://chatgpt.com/connector/oauth/-BSmWqXatII2"

        // The six redirect URIs Gemini registered on a real device; it authorizes on the production /r/ one.
        const val GEMINI_ID = "user_bound_custom-mcp-8569b7990f18a8201022f919"
        const val GEMINI_REDIRECT = "https://oauth-redirect.googleusercontent.com/r/$GEMINI_ID"
        val GEMINI_CALLBACKS =
            listOf(
                "https://oauth-redirect-sandbox.googleusercontent.com/r/$GEMINI_ID",
                "https://oauth-redirect-test.googleusercontent.com/r/$GEMINI_ID",
                GEMINI_REDIRECT,
                "https://oauth-redirect-sandbox.googleusercontent.com/a/$GEMINI_ID",
                "https://oauth-redirect-test.googleusercontent.com/a/$GEMINI_ID",
                "https://oauth-redirect.googleusercontent.com/a/$GEMINI_ID",
            )
        const val HTTP_TIMEOUT_MS = 15_000
        const val STATUS_TIMEOUT_MS = 30_000L
        val SETTLED_STATES = setOf("approved", "denied", "expired")
    }
}
