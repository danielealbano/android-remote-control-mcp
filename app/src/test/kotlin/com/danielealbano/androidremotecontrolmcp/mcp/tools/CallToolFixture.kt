package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CallParty
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import com.danielealbano.androidremotecontrolmcp.services.mcp.CallsToolDeps
import com.danielealbano.androidremotecontrolmcp.services.mcp.PrivacyToolDeps
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotRedactor
import com.danielealbano.androidremotecontrolmcp.testutil.PrivacyToolTestDoubles
import io.mockk.coEvery
import io.mockk.mockk
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.JsonObject

/**
 * The calls tools over a mocked [CallsManager] and [CallPartyResolver] (each number its own party, no contact), a
 * real [IdempotencyStore] on the test's scheduler, the passthrough gate and a real substitutor over [pseudonyms].
 */
internal class CallToolFixture(
    scope: TestScope,
    privacyEnabled: Boolean = false,
    limits: LimitsConfig = LimitsConfig(),
) {
    val manager = mockk<CallsManager>()
    val resolver =
        mockk<CallPartyResolver> {
            coEvery { resolve(any(), any()) } answers { firstArg<List<String?>>().map { CallParty(it, null) } }
        }
    val pseudonyms = PseudonymStore()
    private val privacyModeManager =
        mockk<PrivacyModeManager> { coEvery { currentConfig() } returns PrivacyModeConfig(enabled = privacyEnabled) }
    private val store = IdempotencyStore(StandardTestDispatcher(scope.testScheduler))
    private val privacy =
        PrivacyToolDeps(
            PrivacyToolTestDoubles.passthroughGate(),
            PlaceholderSubstitutor(pseudonyms),
            ScreenshotRedactor(),
        )
    private val context =
        CallToolContext(CallsToolDeps(manager, store, privacyModeManager, resolver), privacy, PREFIX, limits)
    private val tools = callReadTools(context) + callActionTools(context)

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
