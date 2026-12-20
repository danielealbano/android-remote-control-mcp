package com.danielealbano.androidremotecontrolmcp.services.mcp

import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.integration.McpIntegrationTestHelper
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ALL_TOOL_CATEGORIES
import com.danielealbano.androidremotecontrolmcp.mcp.tools.McpToolUtils
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolUsageRecorder
import com.danielealbano.androidremotecontrolmcp.mcp.tools.toolActionTextRes
import com.danielealbano.androidremotecontrolmcp.services.accessibility.CompactTreeFormatter
import com.danielealbano.androidremotecontrolmcp.services.accessibility.McpAccessibilityService
import com.danielealbano.androidremotecontrolmcp.services.accessibility.WebViewNodeMerger
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotRedactor
import com.danielealbano.androidremotecontrolmcp.services.shell.ShellScratchDirectory
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File

@DisplayName("McpToolRegistration")
class McpToolRegistrationTest {
    private val deps = McpIntegrationTestHelper.createMockDependencies()

    private fun registration(toolUsageRecorder: ToolUsageRecorder = ToolUsageRecorder.NONE) =
        McpToolRegistration(
            deps.serverLog,
            deps.inFlightToolCalls,
            AccessibilityToolDeps(
                deps.actionExecutor,
                deps.accessibilityServiceProvider,
                deps.treeParser,
                deps.elementFinder,
                deps.nodeCache,
                deps.typeInputController,
            ),
            ScreenToolDeps(
                deps.screenCaptureProvider,
                CompactTreeFormatter(),
                deps.screenshotAnnotator,
                deps.screenshotEncoder,
                deps.screenStateSnapshotCache,
                WebViewNodeMerger(),
                deps.nodeImageCropper,
            ),
            PrivacyToolDeps(deps.privacyToolGate, deps.placeholderSubstitutor, ScreenshotRedactor()),
            DeviceToolDeps(
                deps.storageLocationProvider,
                deps.fileOperationProvider,
                deps.appManager,
                deps.cameraProvider,
                deps.intentDispatcher,
                deps.locationProvider,
                deps.screenWaker,
            ),
            InboxToolDeps(deps.notificationProvider, deps.sharedContentInbox, deps.ephemeralFileLinkService),
            ShellToolDeps(
                deps.shellToolContext.processManager,
                deps.shellToolContext.authorizer,
                deps.shellToolContext.settingsRepository,
                mockk<ShellScratchDirectory> { every { path() } returns File("/scratch") },
            ),
            ContactsToolDeps(deps.contactsManager, deps.idempotencyStore, deps.privacyModeManager),
            McpIntegrationTestHelper.callsToolDeps(deps),
            SmsToolDeps(mockk(), deps.idempotencyStore, deps.privacyModeManager),
            CalendarToolDeps(deps.calendarManager, deps.idempotencyStore, deps.privacyModeManager),
            toolUsageRecorder,
            context = mockk(),
        )

    /** The tool names [McpToolRegistration.registerAll] puts on a fresh SDK server. */
    private fun registered(
        deviceSlug: String = "",
        perms: ToolPermissionsConfig = ToolPermissionsConfig(),
    ): Set<String> = registeredServer(registration(), deviceSlug, perms).tools.keys.toSet()

    /** A fresh SDK server with every tool [registration] registers. */
    private fun registeredServer(
        registration: McpToolRegistration,
        deviceSlug: String = "",
        perms: ToolPermissionsConfig = ToolPermissionsConfig(),
        indicatorEnabled: Boolean = false,
        waitSeconds: Int = DEFAULT_WAIT_SECONDS,
    ): Server {
        val server =
            Server(
                serverInfo = Implementation(name = "test", version = "test"),
                options =
                    ServerOptions(
                        capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false)),
                    ),
            )
        registration.registerAll(
            server,
            McpToolUtils.buildToolNamePrefix(deviceSlug),
            perms,
            ServerConfig(toolCallIndicatorEnabled = indicatorEnabled, toolCallIndicatorWaitSeconds = waitSeconds),
        ) { McpIntegrationTestHelper.TEST_BASE_URL }
        return server
    }

    @Test
    fun `registers the same tools as the integration wiring`() {
        val expected = McpIntegrationTestHelper.createSdkServer(deps).tools.keys

        val actual = registered()

        assertTrue(expected.isNotEmpty())
        assertEquals(expected, actual)
    }

    @Test
    fun `every registered tool has its own action key in the descriptor list`() {
        val prefix = McpToolUtils.buildToolNamePrefix(DEVICE_SLUG)
        val registeredNames =
            registered(deviceSlug = DEVICE_SLUG, perms = ToolPermissionsConfig(disabledTools = emptySet()))
                .map { it.removePrefix(prefix) }
                .toSet()
        val descriptors = ALL_TOOL_CATEGORIES.flatMap { it.tools }
        val names = descriptors.map { it.toolName }.toSet()

        assertEquals(descriptors.size, names.size)
        assertEquals(registeredNames, names)
        assertTrue(registeredNames.all { toolActionTextRes(it) != null })
    }

    @Test
    fun `every tool carries the device prefix`() {
        val prefix = McpToolUtils.buildToolNamePrefix(DEVICE_SLUG)

        val actual = registered(deviceSlug = DEVICE_SLUG)

        assertEquals(McpIntegrationTestHelper.createSdkServer(deps, DEVICE_SLUG).tools.keys, actual)
        assertTrue(actual.all { it.startsWith(prefix) }, "$actual")
    }

    @Test
    fun `a disabled tool is left out`() {
        val all = registered()
        val name = McpToolUtils.buildToolNamePrefix("") + DISABLED_TOOL

        val disabledTools = ToolPermissionsConfig.OFF_BY_DEFAULT_TOOLS + DISABLED_TOOL
        val actual = registered(perms = ToolPermissionsConfig(disabledTools = disabledTools))

        assertTrue(name in all, "$all")
        assertFalse(name in actual, "$actual")
        assertEquals(all - name, actual)
    }

    @Test
    fun `the registered tools tell the usage recorder of a successful call`() =
        runTest {
            var successes = 0
            val recorder =
                object : ToolUsageRecorder {
                    override fun onToolCallSucceeded() {
                        successes++
                    }
                }
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.actionExecutor.pressHome() } returns Result.success(Unit)
            val tool = registeredServer(registration(recorder)).tools.getValue(PRESS_HOME)

            val result = tool.handler(mockk<ClientConnection>(relaxed = true), mockk<CallToolRequest>(relaxed = true))

            assertNotEquals(true, result.isError, "$result")
            assertEquals(1, successes)
        }

    /** Runs [block] with the accessibility service's companion mocked, so no indicator reaches Android. */
    private fun withIndicatorCalls(block: () -> Unit) {
        mockkObject(McpAccessibilityService.Companion)
        try {
            every { McpAccessibilityService.setToolCallIndicatorEnabled(any(), any()) } just Runs
            block()
        } finally {
            unmockkObject(McpAccessibilityService.Companion)
        }
    }

    @Test
    fun `a registration with the indicator on turns it on`() =
        withIndicatorCalls {
            val registration = registration()

            registeredServer(registration, indicatorEnabled = true)

            verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(true, DEFAULT_WAIT_SECONDS) }
        }

    @Test
    fun `registration passes the configured wait at server start`() =
        withIndicatorCalls {
            registeredServer(registration(), indicatorEnabled = true, waitSeconds = WAIT_SECONDS)

            verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(true, WAIT_SECONDS) }
        }

    @Test
    fun `a registration with the indicator off turns it off`() =
        withIndicatorCalls {
            val registration = registration()

            registeredServer(registration, indicatorEnabled = false)

            verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(false, DEFAULT_WAIT_SECONDS) }
            verify(exactly = 0) { McpAccessibilityService.setToolCallIndicatorEnabled(true, DEFAULT_WAIT_SECONDS) }
        }

    @Test
    fun `a release turns the indicator off`() =
        withIndicatorCalls {
            val registration = registration()
            registeredServer(registration, indicatorEnabled = true)

            registration.releaseToolCallIndicator()

            verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(false, DEFAULT_WAIT_SECONDS) }
        }

    @Test
    fun `a release before any registration does nothing`() =
        withIndicatorCalls {
            val registration = registration()

            registration.releaseToolCallIndicator()

            verify(exactly = 0) { McpAccessibilityService.setToolCallIndicatorEnabled(any(), any()) }
        }

    private companion object {
        const val DEFAULT_WAIT_SECONDS = ServerConfig.DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS
        const val WAIT_SECONDS = 27
        const val DEVICE_SLUG = "pixel"
        const val DISABLED_TOOL = "press_home"
        const val PRESS_HOME = "android_press_home"
    }
}
