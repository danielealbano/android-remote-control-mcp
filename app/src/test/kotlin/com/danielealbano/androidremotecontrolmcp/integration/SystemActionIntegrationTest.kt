package com.danielealbano.androidremotecontrolmcp.integration

import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.services.power.WakeScreenOutcome
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("System Action Integration Tests")
class SystemActionIntegrationTest {
    @BeforeEach
    fun setUp() {
        McpIntegrationTestHelper.mockAndroidLog()
    }

    @AfterEach
    fun tearDown() {
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    @Test
    fun `press_home calls actionExecutor and returns success`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.actionExecutor.pressHome() } returns Result.success(Unit)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_press_home", arguments = emptyMap())
                assertNotEquals(true, result.isError)
                assertTrue(result.content.isNotEmpty())
            }
        }

    @Test
    fun `press_back calls actionExecutor and returns success`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.actionExecutor.pressBack() } returns Result.success(Unit)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_press_back", arguments = emptyMap())
                assertNotEquals(true, result.isError)
                assertTrue(result.content.isNotEmpty())
                val text = (result.content[0] as TextContent).text
                assertTrue(text.contains("executed successfully"))
            }
        }

    @Test
    fun `lock_screen calls actionExecutor and returns success`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.actionExecutor.lockScreen() } returns Result.success(Unit)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_lock_screen", arguments = emptyMap())
                assertNotEquals(true, result.isError)
                val text = (result.content[0] as TextContent).text
                assertTrue(text.contains("Lock screen executed successfully"))
                coVerify(exactly = 1) { deps.actionExecutor.lockScreen() }
            }
        }

    @Test
    fun `wake_screen is not listed until it is turned on`() =
        runTest {
            McpIntegrationTestHelper.withTestApplication { client, _ ->
                val toolNames = client.listTools().tools.map { it.name }
                assertFalse(toolNames.contains("android_wake_screen"))
            }
        }

    @Test
    fun `wake_screen turned on calls screenWaker and reports the lock`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.screenWaker.wakeScreen() } returns Result.success(WakeScreenOutcome.LOCKED)
            val perms = ToolPermissionsConfig(disabledTools = emptySet())

            McpIntegrationTestHelper.withTestApplication(deps, perms = perms) { client, _ ->
                val result = client.callTool(name = "android_wake_screen", arguments = emptyMap())
                assertNotEquals(true, result.isError)
                val text = (result.content[0] as TextContent).text
                assertTrue(text.contains("needs the user's credentials"))
                coVerify(exactly = 1) { deps.screenWaker.wakeScreen() }
            }
        }

    @Test
    fun `dismiss_keyboard reports dismissal when a keyboard was open`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.actionExecutor.dismissKeyboard() } returns Result.success(true)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_dismiss_keyboard", arguments = emptyMap())
                assertNotEquals(true, result.isError)
                val text = (result.content[0] as TextContent).text
                assertTrue(text.contains("Keyboard dismissed"))
            }
        }

    @Test
    fun `dismiss_keyboard reports no-op when no keyboard was open`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            every { deps.accessibilityServiceProvider.isReady() } returns true
            coEvery { deps.actionExecutor.dismissKeyboard() } returns Result.success(false)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val result = client.callTool(name = "android_dismiss_keyboard", arguments = emptyMap())
                assertNotEquals(true, result.isError)
                val text = (result.content[0] as TextContent).text
                assertTrue(text.contains("No keyboard was open"))
            }
        }
}
