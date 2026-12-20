@file:Suppress("TooManyFunctions")

package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.accessibility.AccessibilityServiceProvider
import com.danielealbano.androidremotecontrolmcp.services.accessibility.ActionExecutor
import com.danielealbano.androidremotecontrolmcp.services.power.ScreenWaker
import com.danielealbano.androidremotecontrolmcp.services.power.WakeScreenOutcome
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import javax.inject.Inject

/**
 * Executes a system action via [ActionExecutor], with standard error handling.
 *
 * Checks accessibility service availability, executes the action, and returns
 * a text content response on success. Throws [McpToolException] on failure.
 *
 * @param actionName Human-readable name of the action (for error/success messages).
 * @param action Suspend function that performs the system action and returns [Result].
 * @return [CallToolResult] with confirmation message.
 */
private suspend fun executeSystemAction(
    accessibilityServiceProvider: AccessibilityServiceProvider,
    actionName: String,
    action: suspend () -> Result<Unit>,
): CallToolResult {
    if (!accessibilityServiceProvider.isReady()) {
        throw McpToolException.PermissionDenied(
            "Accessibility service not enabled. Please enable it in Android Settings > Accessibility.",
        )
    }

    val result = action()
    result.onFailure { exception ->
        throw McpToolException.ActionFailed(
            "$actionName failed: ${exception.message ?: "Unknown error"}",
        )
    }

    return McpToolUtils.textResult("$actionName executed successfully")
}

// ─────────────────────────────────────────────────────────────────────────────
// press_back
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `press_back`.
 *
 * Presses the system back button via accessibility global action.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: `{ "content": [{ "type": "text", "text": "Back button press executed successfully" }] }`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if action execution failed
 */
class PressBackHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult =
            executeSystemAction(accessibilityServiceProvider, "Back button press") {
                actionExecutor.pressBack()
            }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description =
                    "Presses the back button (global accessibility action). " +
                        "Returns after the action is performed.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "press_back"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// press_home
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `press_home`.
 *
 * Navigates to the home screen via accessibility global action.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: `{ "content": [{ "type": "text", "text": "Home button press executed successfully" }] }`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if action execution failed
 */
class PressHomeHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult =
            executeSystemAction(accessibilityServiceProvider, "Home button press") {
                actionExecutor.pressHome()
            }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description = "Navigates to the home screen. Returns after the action is performed.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "press_home"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// press_recents
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `press_recents`.
 *
 * Opens the recent apps screen via accessibility global action.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: `{ "content": [{ "type": "text", "text": "Recents button press executed successfully" }] }`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if action execution failed
 */
class PressRecentsHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult =
            executeSystemAction(accessibilityServiceProvider, "Recents button press") {
                actionExecutor.pressRecents()
            }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description = "Opens the recent apps screen. Returns after the action is performed.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "press_recents"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// open_notifications
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `open_notifications`.
 *
 * Pulls down the notification shade via accessibility global action.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: `{ "content": [{ "type": "text", "text": "Open notifications executed successfully" }] }`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if action execution failed
 */
class OpenNotificationsHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult =
            executeSystemAction(accessibilityServiceProvider, "Open notifications") {
                actionExecutor.openNotifications()
            }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description = "Pulls down the notification shade. Returns after the action is performed.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "open_notifications"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// open_quick_settings
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `open_quick_settings`.
 *
 * Opens the quick settings panel via accessibility global action.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: `{ "content": [{ "type": "text", "text": "Open quick settings executed successfully" }] }`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if action execution failed
 */
class OpenQuickSettingsHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult =
            executeSystemAction(accessibilityServiceProvider, "Open quick settings") {
                actionExecutor.openQuickSettings()
            }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description = "Opens the quick settings panel. Returns after the action is performed.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "open_quick_settings"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// lock_screen
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `lock_screen`.
 *
 * Locks the screen via accessibility global action.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: `{ "content": [{ "type": "text", "text": "Lock screen executed successfully" }] }`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if action execution failed
 */
class LockScreenHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult =
            executeSystemAction(accessibilityServiceProvider, "Lock screen") {
                actionExecutor.lockScreen()
            }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description = "Locks the screen.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "lock_screen"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// wake_screen
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `wake_screen`.
 *
 * Turns the screen on via [ScreenWaker]. A lock screen that needs no credentials is dismissed; a locked device
 * stays locked. Off by default: registered only once the user turns it on in Settings, MCP Tools.
 *
 * **Input**: `{}` (no parameters)
 * **Output**: text [RESULT_UNLOCKED], [RESULT_LOCKED] or [RESULT_LOCK_SCREEN_NOT_DISMISSED]
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled: without it Android blocks the app from
 *     launching the activity that turns the screen on while the app is in the background
 *   - ActionFailed if the screen did not turn on
 */
class WakeScreenHandler
    @Inject
    constructor(
        private val screenWaker: ScreenWaker,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult {
            if (!accessibilityServiceProvider.isReady()) {
                throw McpToolException.PermissionDenied(
                    "Accessibility service not enabled. Please enable it in Android Settings > Accessibility.",
                )
            }

            val outcome =
                screenWaker.wakeScreen().getOrElse { exception ->
                    throw McpToolException.ActionFailed(
                        "Wake screen failed: ${exception.message ?: "Unknown error"}",
                    )
                }

            return McpToolUtils.textResult(
                when (outcome) {
                    WakeScreenOutcome.UNLOCKED -> RESULT_UNLOCKED
                    WakeScreenOutcome.LOCKED -> RESULT_LOCKED
                    WakeScreenOutcome.LOCK_SCREEN_NOT_DISMISSED -> RESULT_LOCK_SCREEN_NOT_DISMISSED
                },
            )
        }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description =
                    "Turns the screen on. Dismisses the lock screen only when the device needs no credentials.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "wake_screen"
            const val RESULT_UNLOCKED = "Screen is on and unlocked"
            const val RESULT_LOCKED = "Screen is on. The lock screen is showing and needs the user's credentials"
            const val RESULT_LOCK_SCREEN_NOT_DISMISSED = "Screen is on. Unable to dismiss the lock screen"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// dismiss_keyboard
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `dismiss_keyboard`.
 *
 * Closes the on-screen soft keyboard if one is open. No-op (and never navigates back) when no
 * keyboard is visible — see [ActionExecutor.dismissKeyboard].
 *
 * **Input**: `{}` (no parameters)
 * **Output**: text `"Keyboard dismissed"` or `"No keyboard was open"`
 * **Errors**:
 *   - PermissionDenied if accessibility service is not enabled
 *   - ActionFailed if dismissing the keyboard failed
 */
class DismissKeyboardHandler
    @Inject
    constructor(
        private val actionExecutor: ActionExecutor,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
    ) {
        @Suppress("UnusedParameter")
        suspend fun execute(arguments: JsonObject?): CallToolResult {
            if (!accessibilityServiceProvider.isReady()) {
                throw McpToolException.PermissionDenied(
                    "Accessibility service not enabled. Please enable it in Android Settings > Accessibility.",
                )
            }

            val dismissed =
                actionExecutor.dismissKeyboard().getOrElse { exception ->
                    throw McpToolException.ActionFailed(
                        "Dismiss keyboard failed: ${exception.message ?: "Unknown error"}",
                    )
                }

            return McpToolUtils.textResult(
                if (dismissed) "Keyboard dismissed" else "No keyboard was open",
            )
        }

        fun register(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
        ) {
            registrar.addTool(
                toolName = TOOL_NAME,
                name = "$toolNamePrefix$TOOL_NAME",
                description =
                    "Closes the on-screen keyboard if open; no-op if none (never navigates back). " +
                        "Use after typing to reveal elements it covers.",
                inputSchema =
                    ToolSchema(
                        properties = buildJsonObject {},
                        required = listOf(),
                    ),
            ) { request -> execute(request.arguments) }
        }

        companion object {
            const val TOOL_NAME = "dismiss_keyboard"
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// Registration function
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Registers all system action tools with the given [Server].
 *
 * Called from [McpServerService.startServer] during server startup.
 */
fun registerSystemActionTools(
    registrar: LoggedToolRegistrar,
    actionExecutor: ActionExecutor,
    accessibilityServiceProvider: AccessibilityServiceProvider,
    screenWaker: ScreenWaker,
    toolNamePrefix: String,
    perms: ToolPermissionsConfig,
) {
    if (perms.isToolEnabled(PressBackHandler.TOOL_NAME)) {
        PressBackHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(PressHomeHandler.TOOL_NAME)) {
        PressHomeHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(PressRecentsHandler.TOOL_NAME)) {
        PressRecentsHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(OpenNotificationsHandler.TOOL_NAME)) {
        OpenNotificationsHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(OpenQuickSettingsHandler.TOOL_NAME)) {
        OpenQuickSettingsHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(LockScreenHandler.TOOL_NAME)) {
        LockScreenHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(WakeScreenHandler.TOOL_NAME)) {
        WakeScreenHandler(screenWaker, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
    if (perms.isToolEnabled(DismissKeyboardHandler.TOOL_NAME)) {
        DismissKeyboardHandler(actionExecutor, accessibilityServiceProvider).register(registrar, toolNamePrefix)
    }
}
