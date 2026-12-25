package com.danielealbano.androidremotecontrolmcp.services.mcp

import android.content.Context
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.data.repository.ServerLogRepository
import com.danielealbano.androidremotecontrolmcp.mcp.InFlightToolCalls
import com.danielealbano.androidremotecontrolmcp.mcp.tools.LoggedToolRegistrar
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ReferenceCountedToolCallIndicator
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ShellToolContext
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolCallIndicator
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolUsageRecorder
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerAppManagementTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerCalendarTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerCallTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerCameraTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerContactTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerFileTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerGestureTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerIntentTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerLocationTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerNodeActionTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerNotificationTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerScreenIntrospectionTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerSharingTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerShellTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerSmsTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerSystemActionTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerTextInputTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerTouchActionTools
import com.danielealbano.androidremotecontrolmcp.mcp.tools.registerUtilityTools
import com.danielealbano.androidremotecontrolmcp.services.accessibility.AccessibilityToolCallIndicator
import com.danielealbano.androidremotecontrolmcp.utils.AppListPermissions
import dagger.hilt.android.qualifiers.ApplicationContext
import io.modelcontextprotocol.kotlin.sdk.server.Server
import javax.inject.Inject

/**
 * Registers every MCP tool on the SDK server with the tools' dependencies. Kept out of [McpServerService] so the
 * service stays focused on its lifecycle.
 */
class McpToolRegistration
    @Inject
    constructor(
        private val serverLogRepository: ServerLogRepository,
        private val inFlightToolCalls: InFlightToolCalls,
        private val accessibility: AccessibilityToolDeps,
        private val screen: ScreenToolDeps,
        private val privacy: PrivacyToolDeps,
        private val device: DeviceToolDeps,
        private val inbox: InboxToolDeps,
        private val shell: ShellToolDeps,
        private val contacts: ContactsToolDeps,
        private val calls: CallsToolDeps,
        private val sms: SmsToolDeps,
        private val calendar: CalendarToolDeps,
        private val toolUsageRecorder: ToolUsageRecorder,
        @ApplicationContext private val context: Context,
    ) {
        /** The indicator of the last [registerAll] (the start's thread), turned off by [releaseToolCallIndicator]. */
        @Volatile
        private var toolCallIndicator: ToolCallIndicator = ToolCallIndicator.NONE

        /** Turns the tool-call indicator off when the server stops or fails to start: its window must not stay. */
        fun releaseToolCallIndicator() = toolCallIndicator.setEnabled(false)

        /** Registers every MCP tool on [server]; [currentBaseUrl] is the URL the sharing tools hand out. */
        fun registerAll(
            server: Server,
            toolNamePrefix: String,
            perms: ToolPermissionsConfig,
            config: ServerConfig,
            currentBaseUrl: () -> String,
        ) {
            val toolCallIndicator =
                ReferenceCountedToolCallIndicator(AccessibilityToolCallIndicator(config.toolCallIndicatorWaitSeconds))
            toolCallIndicator.setEnabled(config.toolCallIndicatorEnabled)
            this.toolCallIndicator = toolCallIndicator
            val registrar =
                LoggedToolRegistrar(
                    server,
                    serverLogRepository,
                    toolCallIndicator,
                    inFlightToolCalls,
                    toolUsageRecorder,
                )
            registerAccessibilityToolBundle(registrar, toolNamePrefix, perms, config.limits)
            val d = device
            registerFileTools(registrar, d.storageLocationProvider, d.fileOperationProvider, toolNamePrefix, perms)
            registerAppManagementTools(registrar, d.appManager, privacy.privacyToolGate, toolNamePrefix, perms) {
                AppListPermissions.status(context).allowsListing
            }
            registerCameraTools(
                registrar,
                d.cameraProvider,
                d.fileOperationProvider,
                toolNamePrefix,
                perms,
                config.limits,
            )
            registerIntentTools(registrar, d.intentDispatcher, toolNamePrefix, perms)
            registerNotificationTools(
                registrar,
                inbox.notificationProvider,
                privacy.privacyToolGate,
                privacy.placeholderSubstitutor,
                toolNamePrefix,
                perms,
                config.limits,
            )
            registerLocationTools(registrar, d.locationProvider, privacy.privacyToolGate, toolNamePrefix, perms)
            registerSharingBundle(registrar, toolNamePrefix, perms, config.fileSizeLimit, currentBaseUrl, config.limits)
            registerShellTools(
                registrar,
                ShellToolContext(
                    shell.processManager,
                    shell.authorizer,
                    shell.settingsRepository,
                    shell.scratchDirectory.path()?.absolutePath,
                ),
                toolNamePrefix,
                perms,
            )
            registerContactTools(registrar, contacts, privacy, toolNamePrefix, perms, config.limits)
            registerCallTools(registrar, calls, privacy, toolNamePrefix, perms, config.limits)
            registerSmsTools(registrar, sms, privacy, toolNamePrefix, perms, config.limits)
            registerCalendarTools(registrar, calendar, privacy, toolNamePrefix, perms, config.limits)
        }

        private fun registerAccessibilityToolBundle(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
            perms: ToolPermissionsConfig,
            limits: LimitsConfig,
        ) {
            val a = accessibility
            registerScreenTools(registrar, toolNamePrefix, perms, limits)
            registerSystemActionTools(
                registrar,
                a.actionExecutor,
                a.accessibilityServiceProvider,
                device.screenWaker,
                toolNamePrefix,
                perms,
            )
            registerTouchActionTools(registrar, a.actionExecutor, toolNamePrefix, perms, limits)
            registerGestureTools(registrar, a.actionExecutor, toolNamePrefix, perms, limits)
            registerNodeActionTools(
                registrar,
                a.treeParser,
                a.elementFinder,
                a.actionExecutor,
                a.accessibilityServiceProvider,
                a.nodeCache,
                privacy.privacyToolGate,
                privacy.placeholderSubstitutor,
                screen.webViewNodeMerger,
                toolNamePrefix,
                perms,
                limits,
            )
            registerTextInputTools(
                registrar,
                a.treeParser,
                a.elementFinder,
                a.actionExecutor,
                a.accessibilityServiceProvider,
                a.typeInputController,
                a.nodeCache,
                privacy.privacyToolGate,
                privacy.placeholderSubstitutor,
                toolNamePrefix,
                perms,
                limits,
            )
            registerUtilityTools(
                registrar,
                a.treeParser,
                a.elementFinder,
                a.accessibilityServiceProvider,
                a.nodeCache,
                privacy.privacyToolGate,
                privacy.placeholderSubstitutor,
                toolNamePrefix,
                perms,
                limits,
            )
        }

        private fun registerScreenTools(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
            perms: ToolPermissionsConfig,
            limits: LimitsConfig,
        ) {
            registerScreenIntrospectionTools(
                registrar,
                accessibility.treeParser,
                accessibility.accessibilityServiceProvider,
                screen.screenCaptureProvider,
                screen.compactTreeFormatter,
                screen.screenshotAnnotator,
                screen.screenshotEncoder,
                accessibility.nodeCache,
                screen.screenStateSnapshotCache,
                screen.webViewNodeMerger,
                privacy.privacyToolGate,
                privacy.screenshotRedactor,
                accessibility.actionExecutor,
                screen.nodeImageCropper,
                toolNamePrefix,
                perms,
                limits,
            )
        }

        private fun registerSharingBundle(
            registrar: LoggedToolRegistrar,
            toolNamePrefix: String,
            perms: ToolPermissionsConfig,
            fileSizeLimitMb: Int?,
            currentBaseUrl: () -> String,
            limits: LimitsConfig,
        ) {
            registerSharingTools(
                registrar,
                inbox.sharedContentInbox,
                inbox.ephemeralFileLinkService,
                device.fileOperationProvider,
                fileSizeLimitMb,
                currentBaseUrl,
                privacy.privacyToolGate,
                toolNamePrefix,
                perms,
                limits,
            )
        }
    }
