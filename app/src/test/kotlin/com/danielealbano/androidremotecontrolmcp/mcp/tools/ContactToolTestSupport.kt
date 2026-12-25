package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsManager
import com.danielealbano.androidremotecontrolmcp.services.mcp.ContactsToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotRedactor
import com.danielealbano.androidremotecontrolmcp.testutil.PrivacyToolTestDoubles
import io.mockk.coEvery
import io.mockk.mockk
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal const val PREFIX = "android_"

/**
 * The contacts tools over a mocked [ContactsManager], a real [IdempotencyStore] on the test's scheduler, the
 * passthrough gate and a real substitutor over [pseudonyms], as `LocationToolsTest` sets up its handler.
 */
internal class ContactToolFixture(
    scope: TestScope,
    privacyEnabled: Boolean = false,
    limits: LimitsConfig = LimitsConfig(),
) {
    val manager = mockk<ContactsManager>()
    val pseudonyms = PseudonymStore()
    private val privacyModeManager =
        mockk<PrivacyModeManager> { coEvery { currentConfig() } returns PrivacyModeConfig(enabled = privacyEnabled) }
    private val store = IdempotencyStore(StandardTestDispatcher(scope.testScheduler))
    val gate = PrivacyToolTestDoubles.passthroughGate()
    private val privacy =
        PrivacyToolDeps(
            gate,
            PlaceholderSubstitutor(pseudonyms),
            ScreenshotRedactor(),
        )
    private val context =
        ContactToolContext(ContactsToolDeps(manager, store, privacyModeManager), privacy, PREFIX, limits)
    private val tools = contactReadTools(context) + contactWriteTools(context) + contactGroupTools(context)

    suspend fun call(
        name: String,
        arguments: JsonObject,
    ): CallToolResult = tools.single { it.name == name }.execute(arguments)

    /** The tool's failure, or null when it succeeded. */
    suspend fun failure(
        name: String,
        arguments: JsonObject,
    ): Throwable? = runCatching { call(name, arguments) }.exceptionOrNull()
}

/** The JSON a contacts tool returned, after the untrusted-content warning when there is one. */
internal fun jsonOf(result: CallToolResult): JsonObject =
    Json.parseToJsonElement((result.content.first() as TextContent).text.substringAfter('\n')).jsonObject

/** The first line of a tool's text. */
internal fun firstLineOf(result: CallToolResult): String =
    (result.content.first() as TextContent)
        .text
        .substringBefore('\n')
