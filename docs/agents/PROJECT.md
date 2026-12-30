# Android Remote Control MCP - Project Bible

This document is the source of truth for the Android Remote Control MCP project. It defines the architecture, technical decisions, conventions, and implementation guidelines.

**Project Goal**: Build an Android application that runs as an MCP (Model Context Protocol) server, enabling AI models to fully control an Android device remotely using accessibility services and screenshot capture.

---

## Table of Contents

1. [Architecture](#architecture)
2. [Tech Stack](#tech-stack)
3. [Folder Structure](#folder-structure)
4. [MCP Protocol Implementation](#mcp-protocol-implementation)
5. [MCP Tools Specification](#mcp-tools-specification)
6. [Android-Specific Conventions](#android-specific-conventions)
7. [Kotlin Coding Standards](#kotlin-coding-standards)
8. [UI Design Principles](#ui-design-principles)
9. [Testing Strategy](#testing-strategy)
10. [Build & Deployment](#build--deployment)
11. [Security Practices](#security-practices)
12. [Default Configuration](#default-configuration)
13. [Makefile Targets](#makefile-targets)
14. [Related Documentation](#related-documentation)

---

## Architecture

### Overview

The application is a **service-based Android app** that exposes an MCP server over HTTP (with optional HTTPS). It consists of three main components:

1. **AccessibilityService** — Provides UI introspection and action execution (including screenshot capture via `takeScreenshot()` API on Android 11+)
2. **McpServerService** — Runs the HTTP server implementing MCP protocol
3. **MainActivity** — UI for configuration and control

### Component Details

#### 1. AccessibilityService

- **Type**: Android `AccessibilityService`
- **Purpose**: Introspect UI hierarchy of all apps and perform actions
- **Lifecycle**: Runs as long as enabled in Android Settings (Accessibility)
- **Capabilities**: Traverse accessibility tree (full depth), find elements by text/content description/resource ID/class name, perform actions (click, long-click, scroll, swipe, type text via InputConnection), execute global actions (back, home, recents, notifications, quick settings, lock screen)
- **Implementation**: Extends `android.accessibilityservice.AccessibilityService`, registers for all event types and all packages, stores singleton instance for inter-service communication, uses coroutines for non-blocking operations

#### 2. McpServerService

- **Type**: Android Foreground Service
- **Purpose**: Run HTTP server implementing MCP protocol
- **Lifecycle**: User-controlled via MainActivity (start/stop)
- **Capabilities**: HTTP/HTTPS server using Ktor, MCP JSON-RPC 2.0 protocol, bearer token authentication, configurable binding address (127.0.0.1, 0.0.0.0 or a specific IP of the device), orchestrates calls to AccessibilityService
- **Implementation**: Foreground service with persistent notification, Kotlin coroutines for async request handling, reads configuration from DataStore, exposes Streamable HTTP endpoint at `/mcp` via MCP Kotlin SDK, graceful shutdown on service stop

#### 3. MainActivity

- **Type**: Android Activity (Jetpack Compose UI)
- **Purpose**: Configuration and control interface
- **Features**: Server status display (running/stopped), start/stop MCP server toggle, configuration settings (binding address, port, bearer token, auto-start on boot, auto-start on app open, auto-stop after inactivity, screen-awake timeout, HTTPS toggle and certificate management, remote access tunnel toggle and provider selection), quick links (enable accessibility service), connection info display (with tunnel public URL when connected), server logs viewer (recent server events including MCP tool calls and tunnel events)
- **Implementation**: Material Design 3 with dark mode support, Jetpack Compose, ViewModel for state management, observes service status via Flow/StateFlow

### Inter-Service Communication

**Pattern**: Singleton + StateFlow
- **AccessibilityService**: Stores singleton instance in companion object for direct access (system-managed, long-lived). Also provides screenshot capture via `takeScreenshot()` API (Android 11+)
- **McpServerService**: Exposes status via companion-level StateFlow for UI observation

### Service Lifecycle

The typical startup flow: User opens app → enables Accessibility Service in Android Settings → starts MCP server via button → McpServerService starts as foreground service → starts Ktor HTTP/HTTPS server → MCP server ready on configured address:port → user minimizes app (services continue in background) → MCP clients can connect and control device.

**Auto-start on Boot** (if enabled): Device boots → `BootCompletedReceiver` triggers → if auto-start enabled in settings → McpServerService starts automatically.

**Auto-start on App Open** (if enabled): `MainActivity.onStart()` → `AutoStartOnAppOpenViewModel.onScreenStarted()` → starts the server when Start could (`mcpStartAllowed`: stopped or failed start, accessibility enabled, listener settings allowed), each time the app comes to the foreground: the app-wide `AppScreens` counts the started `MainActivity` instances and the approval screens over them (`ApprovalActivity`, `ElevationApprovalActivity`, through `AppScreens.track`), and only a `MainActivity` start while none of them is started counts. A screen recreated by a configuration change (`isChangingConfigurations` at `onStop()`), one shown again from under another `MainActivity` or an approval screen (a notification can open either on top, the Server screen's pending-approvals button an approval screen), or an app gone again before the settings are read starts nothing. Both auto-start switches of Settings, General stay usable while the server runs. `AdbServiceTrampolineActivity` and `ShareReceiverActivity` run in a task of their own when started in a new task (`taskAffinity=""`), so neither an adb command of the trampoline nor a share brings `MainActivity` forward.

**Auto-stop after Inactivity** (if set): `InactivityTimer` stops the server like the Stop button does once no `tools/call` and no shell command has run for the set minutes. It implements `ServerActivity`, in which the transport counts every authenticated `tools/call` while it runs, whatever its parameters and outcome, and `ShellProcessManager` every command until its process ends. It uses one exact `AlarmManager` alarm with a listener (no exact alarm permission needed), since a coroutine's `delay` stops counting while the phone sleeps. An alarm Android delivers late, in deep Doze without the battery optimization exemption, is covered by refusing the first tool call after the time is up, which stops the server too. The Event Channel is not part of it.

### Threading Model

- **Main Thread**: UI operations only (Compose, Activity lifecycle)
- **IO Dispatcher**: Network operations (Ktor server, HTTP requests)
- **Default Dispatcher**: CPU-intensive operations (screenshot encoding, accessibility tree parsing)
- **Service Operations**: All AccessibilityService operations must be posted to main thread (Android requirement)

---

## Tech Stack

### Core Technologies

- **Language**: Kotlin 2.3.10 (latest stable, Feb 2026)
- **Android Gradle Plugin (AGP)**: 8.13 (latest stable 8.x)
- **Gradle**: 8.14.4 (latest stable 8.x)
- **KSP**: 2.3.5 (Kotlin Symbol Processing, decoupled from Kotlin since 2.3.0)
- **Android SDK**: Target API 34 (Android 14), Minimum API 33 (Android 13 Tiramisu)
- **JDK**: Java 17 (standard for Android development)

### Frameworks & Libraries

- **Jetpack Compose**: UI framework (Material Design 3)
- **Lifecycle**: ViewModel, LiveData, Flow
- **DataStore**: Settings persistence (modern replacement for SharedPreferences)
- **Hilt**: Dependency injection (Dagger-based, official Android DI)
- **Ktor Server**: HTTP/HTTPS server (Kotlin-native, async, coroutine-based). `Http2RequestAuthority` reads an internal class of its Netty engine: an update may break it, and it MUST then be fixed, never removed (see "Public base URL")
- **MCP Kotlin SDK**: Official Model Context Protocol implementation v0.15.0 (from Anthropic/ModelContextProtocol), including `Server`, the Streamable HTTP server transport (`StreamableHttpServerTransport`, served statelessly by our own `/mcp` endpoint), and type-safe tool registration via `Server.addTool()`
- **SLF4J-Android**: Routes MCP SDK internal SLF4J logs to `android.util.Log`
- **Kotlinx Serialization**: JSON serialization for MCP protocol
- **Kotlinx Coroutines**: Async/concurrency
- **OkHttp**: 5.5.0, the free E2E tunnel's HTTP/2 duplex control stream, `/issue`, Certificate Transparency and tunnel service status calls (duplex request bodies are not expressible through the Ktor client), and `android_download_from_url` (its socket factory is where "Block Local Network Downloads" checks every connection)
- **Android Log**: Logging (standard Android Log class)
- **Accompanist**: Compose utilities (permissions handling)
- **Google Play Services Location**: Device location via FusedLocationProviderClient
- **Shizuku API**: 13.1.5 (`dev.rikka.shizuku:api`, `dev.rikka.shizuku:aidl`, `dev.rikka.shizuku:provider`, MIT), optional elevated shell commands through a Shizuku UserService, or through the server's process API (`IShizukuService.newProcess`, deprecated upstream and planned for removal in Shizuku API 14) when Shizuku does not start the UserService; `rikka.shizuku.ShizukuProvider` is declared disabled and enabled only while elevated commands are allowed, and Sui auto-initialization is turned off
- **ProcessPhoenix**: 3.0.0 (`com.jakewharton:process-phoenix`, Apache-2.0), the Shell settings' Restart app button: relaunches the app without a force-stop (which would turn off its accessibility service) so Shizuku can connect after elevated commands are turned on; `McpApplication` skips its startup work in the library's `:phoenix` process

### Testing

- **JUnit 5**: Unit test framework
- **MockK**: Mocking framework for Kotlin
- **Turbine**: Flow testing library
- **MockWebServer3 + okhttp-tls**: TLS/HTTP-2 mock server and test certificates for the free E2E tunnel client tests and the download client tests
- **Compose UI Test**: Jetpack Compose testing
- **Testcontainers Kotlin**: Container-based E2E tests
- **MCP Kotlin SDK Client**: SDK `Client` + `StreamableHttpClientTransport` for E2E tests

### Build Tools

- **Gradle 8.x**: Build system (Kotlin DSL)
- **Makefile**: Development workflow automation
- **ktlint** and **detekt**: Kotlin linting

---

## Folder Structure

- `app/src/main/java/com/danielealbano/androidremotecontrolmcp/mcp/Http2RequestAuthority.java` — the only Java source, because Kotlin cannot reach the Ktor internal class it reads (see "Public base URL")
- `app/src/main/kotlin/com/danielealbano/androidremotecontrolmcp/`
  - `McpApplication.kt` — Application class (Hilt setup), `McpNotificationChannels.kt` (registers every notification category of the app, again on a language change)
  - `services/accessibility/` — `McpAccessibilityService.kt`, `AccessibilityTreeParser.kt`, `ElementFinder.kt`, `ActionExecutor.kt`, `ActionExecutorImpl.kt`, `AccessibilityServiceProvider.kt`, `AccessibilityServiceProviderImpl.kt`, `TypeInputController.kt`, `TypeInputControllerImpl.kt`, `ScreenInfo.kt`, `CompactTreeFormatter.kt`, `ScreenStateFormatOptions.kt`, `AccessibilityNodeCache.kt`, `AccessibilityNodeCacheImpl.kt`, `NodeCutRule.kt`, `DragSegment.kt`, `ToolCallIndicatorController.kt`, `ToolCallIndicatorWindow.kt`, `ToolCallIndicatorText.kt`, `McpToolCallIndicators.kt` (the tool-call banner and the screen-awake window, both driven by the tool calls), `ScreenAwakeToolCallIndicator.kt`, `ScreenAwakeController.kt`, `ScreenAwakeConnection.kt`, `ScreenAwakeOverlay.kt`, `ScreenStateObserver.kt` (the opt-in screen-awake window)
  - `services/screencapture/` — `ScreenCaptureProvider.kt`, `ScreenCaptureProviderImpl.kt`, `ScreenshotEncoder.kt`, `ScreenshotAnnotator.kt`, `ScreenshotPacer.kt`, `ApiLevelProvider.kt`, `NodeImageCropper.kt`
  - `services/storage/` — `StorageLocationProvider.kt`, `StorageLocationProviderImpl.kt`, `FileOperationProvider.kt`, `FileOperationProviderImpl.kt`, `DownloadHttpClient.kt`, `LocalNetworkAddress.kt`, `LocalNetworkBlockingSocketFactory.kt`
  - `services/apps/` — `AppManager.kt`, `AppManagerImpl.kt`
  - `services/camera/` — `CameraProvider.kt`, `CameraProviderImpl.kt`, `ServiceLifecycleOwner.kt`
  - `services/location/` — `LocationProvider.kt`, `LocationProviderImpl.kt`
  - `services/contacts/` — `ContactsManager.kt`, `ContactsManagerImpl.kt`, `ContactsErrorMapping.kt`, `ContactsError.kt`, `ContactsPlatform.kt`, `AndroidContactsPlatform.kt`, `AndroidContactsConversions.kt`, `ContactEntrySpecs.kt`, `ContactRows.kt`, `ContactAccounts.kt`, `ContactSearch.kt`, `PhoneShapedQuery.kt`, `ContactReader.kt`, `ContactWrites.kt`, `ContactWriter.kt`, `ContactGroups.kt`, `ContactUpdateState.kt`, `ContactUpdateWrites.kt`, `ContactUpdateOperations.kt`, `ContactUpdatePlanner.kt`, `GroupIdOf.kt`, `NeedsTarget.kt`, `ContactNumberLookup.kt`
  - `services/calls/` — `CallsManager.kt`, `CallsManagerImpl.kt`, `CallsError.kt`, `CallsErrorMapping.kt`, `CallsPlatform.kt`, `AndroidCallsPlatform.kt` (the only user of the deprecated Telecom and Telephony call APIs), `CallLogPlatform.kt`, `AndroidCallLogPlatform.kt`, `SimAccounts.kt`, `CallStates.kt`, `CallLogSearch.kt`, `CallPartyResolver.kt`
  - `services/sms/` — `SmsProvider.kt` (with the filter, row, request and result types), `SmsProviderImpl.kt`, `SmsPlatform.kt`, `AndroidSmsPlatform.kt` (the provider queries and the number matching), `AndroidPreparedSms.kt` (submits the parts and receives their sent results), `SmsSendTracker.kt`
  - `services/calendar/` — `CalendarManager.kt`, `CalendarManagerImpl.kt`, `CalendarError.kt`, `CalendarErrorMapping.kt`, `CalendarPlatform.kt`, `AndroidCalendarPlatform.kt`, `CalendarColumns.kt`, `CalendarList.kt`, `EventState.kt`, `EventTimes.kt`, `Recurrence.kt`, `RecurrenceDates.kt`, `EventSearch.kt`, `EventReader.kt`, `EventValues.kt`, `EventChanges.kt`, `RelatedRows.kt`, `EventWriter.kt`, `EventScopes.kt`, `OccurrencePlans.kt`, `SeriesPlans.kt`, `WritePlan.kt`, `EventUpdatePlanner.kt`, `EventDeletes.kt`, `EventResponses.kt`
  - `services/channel/` — `EventChannelService.kt`, `EventDispatcher.kt`, `EventDispatcherImpl.kt`, `GeofenceChannelController.kt`, `listeners/` (`NotificationEventListener.kt`, `WifiEventListener.kt`, `CallEventListener.kt`, `SmsEventListener.kt`)
  - `services/mcp/` — `McpServerService.kt`, `McpToolRegistration.kt`, `McpToolDependencies.kt`, `ContactsToolDeps.kt`, `CallsToolDeps.kt`, `CalendarToolDeps.kt`, `SmsToolDeps.kt`, `ServerStartTracker.kt`, `InactivityTimer.kt` (stops the server when it is not used), `WakeAlarm.kt`, `InactivityStopNotifier.kt`, `McpServerStarter.kt` (starts or restarts the server with the saved settings for the "Register with" card, in the app's scope), `BootCompletedReceiver.kt`, `AdbConfigHandler.kt`, `AdbConfigReceiver.kt`, `AdbServiceTrampolineActivity.kt`
  - `services/tunnel/` — `TunnelProvider.kt`, `TunnelManager.kt`, `TunnelListenerHost.kt`, `TunnelClientAddresses.kt`, `TunnelTlsContext.kt`, `CloudflareTunnelProvider.kt`, `CloudflaredBinaryResolver.kt`, `AndroidCloudflareBinaryResolver.kt`, `NgrokTunnelProvider.kt`
  - `services/tunnel/arctunnel/` — free E2E tunnel client (`android-remote-control-mcp-tunneld` protocol v2): `ArcTunnelServiceStatus.kt`, `ArcTunnelServiceStatusWatcher.kt`, `ArcTunnelServiceAlerts.kt`, `ArcTunnelHosts.kt`, `ArcTunnelEnv.kt`, `ArcTunnelPem.kt`, `ArcTunnelSockets.kt`, `ArcTunnelWire.kt`, `ArcTunnelFrames.kt`, `ArcTunnelCsr.kt`, `ArcTunnelSessions.kt`, `ArcTunnelKeyStore.kt`, `AndroidArcTunnelKeyStore.kt`, `ArcTunnelDeviceProps.kt`, `ArcTunnelIdentity.kt`, `ArcTunnelNet.kt`, `ArcTunnelHttp.kt`, `ArcTunnelDialBack.kt`, `ArcTunnelKeepalive.kt`, `ArcTunnelEnrollRetry.kt`, `ArcTunnelIssueRetry.kt`, `ArcTunnelEnroller.kt`, `ArcTunnelIdentityStore.kt`, `ArcTunnelBackoff.kt`, `ArcTunnelLocalConnect.kt`, `ArcTunnelSplice.kt`, `ArcTunnelWatchdog.kt`, `ArcTunnelControlEvents.kt`, `ArcTunnelOpenHandler.kt`, `ArcTunnelControl.kt`, `ArcTunnelMoveTarget.kt`, `ArcTunnelEnrollment.kt`, `ArcTunnelEnrollmentFlow.kt`, `ArcTunnelStartTracker.kt`, `ArcTunnelEnrollmentImpl.kt`, `ArcTunnelEnrollService.kt`, `ArcTunnelRenewals.kt`, `ArcTunnelRenewalsImpl.kt`, `ArcTunnelCtNotifier.kt`, `ArcTunnelCtAlerts.kt`, `ArcTunnelCtMonitor.kt`, `ArcTunnelCertSwap.kt`, `ArcTunnelProvider.kt`, `ArcTunnelProblemText.kt` (the text of a tunnel service problem in the user's language)
  - `services/shell/` — shell tools: `CommandPatterns.kt`, `ShellScript.kt`, `ShellOutputBuffer.kt`, `ShellBackend.kt`, `AppShellBackend.kt`, `SuShellBackend.kt`, `ShizukuApi.kt`, `ShizukuStatus.kt`, `ShizukuProviderSwitch.kt`, `AppRestarter.kt`, `ShellProcessHost.kt`, `ShellUserService.kt` (runs in the helper process Shizuku starts), `ShizukuProcessShells.kt` (runs commands through Shizuku's process API when the helper does not start), `ShizukuHelperFailures.kt` (remembers that the helper did not start), `ShizukuShellBackend.kt`, `ElevatedShellSelector.kt`, `ShellProcess.kt`, `ShellProcessTable.kt`, `ShellStartRefusedException.kt`, `ShellAudit.kt`, `ShellProcessWatcher.kt`, `ShellProcessManager.kt`, `ShellScratchDirectory.kt`, `ShellCommandAuthorizer.kt`, `ShellLifecycle.kt`, `ShellAdbConfigApplier.kt`
  - `services/shell/approval/` — `ElevationApproval.kt`, `ElevationApprovalNotifierImpl.kt`, `ElevationApprovalReceiver.kt`
  - `services/star/` — `StarPromptUsageRecorder.kt` (records the days with a successful tool call for the GitHub star card)
  - `mcp/` — `McpServer.kt`, `McpListenerRules.kt`, `McpListenerRulesImpl.kt`, `McpStatelessTransport.kt`, `InFlightToolCalls.kt`, `ServerActivity.kt`, `IdempotencyStore.kt`, `McpToolException.kt`, `CertificateManager.kt`
  - `mcp/tools/` — `McpToolUtils.kt`, `ToolUsageRecorder.kt`, `TreeFingerprint.kt`, `ScreenIntrospectionTools.kt`, `GetNodeScreenshotsTool.kt`, `NodeScreenshotSession.kt`, `NodeScreenshotReads.kt`, `NodeScreenshotScroller.kt`, `NodeScreenshotCapture.kt`, `NodeScreenshotContext.kt`, `NodeScreenshotRounds.kt`, `NodeScreenshotParts.kt`, `NodeScreenshotLines.kt`, `TouchActionTools.kt`, `NodeActionTools.kt`, `NodeTargetResolver.kt`, `TextInputTools.kt`, `SystemActionTools.kt`, `GestureTools.kt`, `UtilityTools.kt`, `FileTools.kt`, `AppManagementTools.kt`, `CameraTools.kt`, `LocationTools.kt`, `ShellToolParams.kt`, `ShellToolJson.kt`, `ShellToolDescriptions.kt`, `ShellTools.kt`, `StrictArguments.kt`, `ContactArgumentReader.kt`, `ContactCreateParams.kt`, `ContactOperationParams.kt`, `ContactPrivacyBatch.kt`, `ContactToolJson.kt`, `ContactToolSchemas.kt`, `ContactToolDescriptions.kt`, `ContactReadTools.kt`, `ContactWriteTools.kt`, `ContactGroupTools.kt`, `ContactTools.kt`, `CallTools.kt`, `CallToolDescriptions.kt`, `CallToolSchemas.kt`, `CallToolJson.kt`, `CallReadTools.kt`, `CallActionTools.kt`, `CalendarTools.kt`, `CalendarToolDescriptions.kt`, `CalendarToolSchemas.kt`, `CalendarToolCodes.kt`, `CalendarTimeParams.kt`, `CalendarEventParams.kt`, `CalendarToolJson.kt`, `CalendarReadTools.kt`, `CalendarWriteTools.kt`, `CalendarEventWriteTools.kt`, `SmsToolSchemas.kt`, `SmsTools.kt`, `McpToolDisplayNames.kt` (the tools as Settings, MCP Tools lists them, with their names in the user's language, which the tool-call overlay shows too)
  - `mcp/auth/` — `BearerTokenAuth.kt`
  - `ui/` — `MainActivity.kt`, `AppScreens.kt`, `ApprovalActivity.kt`, `ShareReceiverActivity.kt`, `NetworkChangeWatcher.kt`, `ElevationApprovalActivity.kt`
  - `ui/navigation/` — `Routes.kt`
  - `ui/theme/` — `Theme.kt`, `Color.kt`, `Type.kt`
  - `ui/screens/` — `MainScreen.kt`, `ServerTabScreen.kt`, `ServerScreen.kt`, `LogsScreen.kt`, `SettingsScreen.kt`, `AboutScreen.kt`, `AboutLinks.kt`, `ApprovalScreen.kt`, `ElevationApprovalScreen.kt`
  - `ui/screens/settings/` — `SettingsIndexScreen.kt`, `GeneralSettingsScreen.kt`, `ChoiceSlider.kt` (the slider over fixed choices that Auto-stop after inactivity and Screen-awake timeout share), `ScreenAwakeSlider.kt`, `AccessSettingsScreen.kt`, `SecuritySettingsScreen.kt`, `OAuthClientsScreen.kt`, `PermissionsSettingsScreen.kt`, `McpToolsSettingsScreen.kt`, `PrivacySettingsScreen.kt`, `StorageSettingsScreen.kt`, `TunnelSettingsScreen.kt`, `ArcTunnelSettingsSection.kt`, `ChannelSettingsScreen.kt`, `NotificationFilterScreen.kt`, `WifiMonitorScreen.kt`, `CallsMonitorScreen.kt`, `ShellSettingsScreen.kt`, `ShellElevationSection.kt`, `StorageLocationLabels.kt` (the names of the built-in storage locations in the user's language)
  - `ui/components/` — `ServerStatusCard.kt`, `ConnectionInfoCard.kt`, `ServerLogsSection.kt`, `ArcTunnelRenewalBlock.kt`, `CalloutCard.kt`, `PrivacyModeCard.kt`, `RegisterWithCard.kt` + `RegisterLinks.kt` + `RegisterFlow.kt` + `RegisterFlowDialog.kt` (the "Register with" card: every button copies the URL and opens in the default browser Claude's pre-filled add-connector form or ChatGPT's and Gemini's pages; a button tapped before the URL can be registered asks to start or restart the server and to turn on OAuth, then waits for the URL; shown until dismissed, back when a tunnel is turned on), `BatteryOptimizationCard.kt`, `UpdateAvailableBanner.kt`, `StarCard.kt` (the GitHub star card), `TopBarParts.kt`, `LiveRegionChanges.kt`
  - `ui/viewmodels/` — `MainViewModel.kt`, `AutoStartOnAppOpenViewModel.kt`, `ArcTunnelViewModel.kt`, `ArcTunnelRenewalViewModel.kt`, `AccessViewModel.kt`, `ApprovalViewModel.kt`, `ChannelViewModel.kt`, `LogsViewModel.kt`, `OAuthClientsViewModel.kt`, `PrivacyViewModel.kt`, `RegisterViewModel.kt`, `UpdateViewModel.kt`, `ShellSettingsViewModel.kt`, `ShellLimitEditor.kt`, `ElevationApprovalViewModel.kt`
  - `data/repository/` — `SettingsRepository.kt`, `SettingsRepositoryImpl.kt`, `CloudflareTunnelSettings.kt`, `ArcTunnelSettings.kt`, `ArcTunnelSettingsImpl.kt`, `DownloadSettings.kt`, `DownloadSettingsImpl.kt`, `ShellSettings.kt`, `ShellSettingsImpl.kt`, `ContactsSettings.kt`, `ContactsSettingsImpl.kt`, `EventChannelSettings.kt`, `EventChannelSettingsImpl.kt`, `StarPromptSettings.kt`, `StarPromptSettingsImpl.kt`, `AutoStartOnAppOpenSettings.kt`, `AutoStopSettings.kt`, `ToolCallIndicatorSettings.kt`, `ScreenAwakeSettings.kt` (single settings of `SettingsRepositoryImpl`, kept apart for detekt's size limits), `SettingsChangeTexts.kt` (the server log text of settings changes)
  - `data/model/` — `ServerConfig.kt`, `ServerStatus.kt`, `ServerLogEntry.kt`, `BindingAddress.kt`, `CertificateSource.kt`, `ScreenshotData.kt`, `TunnelProviderType.kt`, `TunnelStatus.kt`, `StorageLocation.kt`, `FileInfo.kt`, `AppInfo.kt`, `AppFilter.kt`, `CameraInfo.kt`, `CameraResolution.kt`, `LocationData.kt`, `ShellConfig.kt`, `ContactModels.kt`, `CallModels.kt`, `CalendarModels.kt`, `EventChannelConfig.kt`, `ChannelEvent.kt`, `ChannelEventFactory.kt`, `ChannelConnectionStatus.kt`, `SettingProblem.kt` (why a setting value was refused, with its English message, for translated field errors), `SettingProblemText.kt` (the text of each reason), `BuiltinLocationName.kt` (the name of a built-in storage location in parts)
  - `di/` — `AppModule.kt`, `ShellModule.kt`
  - `utils/` — `NetworkUtils.kt`, `PermissionUtils.kt`, `CallsPermissions.kt`, `CalendarPermissions.kt`, `SmsPermissions.kt`, `Logger.kt`, `RecentsUtils.kt`, `LanguageChangeCallback.kt` + `LanguageChangeWatcher.kt` (run code when the user's languages change), `ListText.kt` (a list in the user's language), `UiText.kt` (text for the user held as a string resource with its format arguments, resolved when shown or, for the server log, when written; `textAsReceived` carries text from elsewhere as is)
- `app/src/main/res/` — `values/strings.xml`, `values/themes.xml`, `drawable/`, `mipmap/`, `xml/accessibility_service_config.xml`
- `app/src/main/aidl/com/danielealbano/androidremotecontrolmcp/services/shell/` — `IShellService.aidl`, `IShellProcessCallback.aidl` (Shizuku UserService interface)
- `app/src/main/AndroidManifest.xml`
- `app/src/debug/` — `AndroidManifest.xml` (debug overlay), `kotlin/.../debug/E2EConfigReceiver.kt`, `E2EArcTunnelStatus.kt`, `E2EArcTunnelChainProbe.kt`, `E2EArcTunnelLabels.kt`, `E2EContactPhotoReceiver.kt`
- `app/src/test/kotlin/` — Unit tests and JVM-based integration tests
- `app/src/test/kotlin/.../integration/` — Integration tests (Ktor `testApplication`, no emulator)
- `e2e-tests/` — E2E tests (redroid/Podman, JVM-only module)
- `scripts/translations/` — the translation scripts (`translate.py`, `regional.py`, `translations.py`, their prompts and tests); `translations/glossary/` — the glossary of each language (see "Translations (UI)")
- `gradle/libs.versions.toml` — Gradle version catalog
- `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`
- `Makefile`, `CLAUDE.md`, `README.md`, `README.zh-CN.md` (the Simplified Chinese copy of `README.md`, see "Translations (UI)"), `LICENSE.md`, `THIRD_PARTY_LICENSES.md`
- `.github/workflows/ci.yml` — GitHub Actions CI workflow
- `docs/` — user documentation published at https://arc.danielealbano.me: `README.md` (table of contents and sidebar), `getting-started/`, `guides/`, `tools/` (one page per tool category, `overview.md` lists them), `assets/`; `agents/` and `plans/` are never published
- `.github/workflows/docs-site.yml` (publishes the site), `.github/workflows/docs-site-preview.yml` (builds pull request previews), `.github/actions/build-docs-site/` (build steps shared by both)
- `gh-pages` branch — the Starlight project of the docs site (`scripts/sync-docs.mjs` copies `docs/` into it); GitHub Pages never serves it as is

---

## MCP Protocol Implementation

### Protocol Overview

The application implements the **Model Context Protocol (MCP)** specification from Anthropic/ModelContextProtocol. MCP is a JSON-RPC 2.0 based protocol that enables AI models to interact with external tools and resources. The official **MCP Kotlin/JVM SDK** is used for message parsing/serialization, tool registration, error handling, and type-safe tool definitions.

### Transport Layer

- **Transport**: Streamable HTTP (JSON-only, no SSE) via the MCP Kotlin SDK's `StreamableHttpServerTransport(enableJsonResponse = true)`
- **Endpoint**: `POST /mcp` — Single MCP endpoint handling all protocol messages (initialize, tools/list, tools/call, etc.); `GET`/`DELETE` get `405` with `Allow: POST`
- **Stateless**: every POST is served by a session of its own, with no session id (`installMcpStatelessTransport` in `McpStatelessTransport.kt`). It reproduces the SDK's `mcpStatelessStreamableHttp`, which gives no access to the per-request session, so that session can handle `notifications/cancelled`
- **Cancellation**: a tool call runs in its HTTP request's coroutine. The client closing the request (the Netty channel of the connection, or of its HTTP/2 stream, closes) cancels it. A `notifications/cancelled` cancels the call it names through `InFlightToolCalls`, which tracks every running call by its caller (the SHA-256 of the bearer credential, or `open` without one, bound to the request's SDK session so a call finds it whether the session runs it inline or, after a batched `notifications/initialized`, in its own scope) and JSON-RPC id: it acts only on a call of the same caller and only when exactly one of that caller's running calls has the id (an ambiguous id cancels nothing and is logged as a warning, an unknown one is ignored). The call it cancels answers with an `isError` result, whatever the tool made of the cancellation (`cancellableToolHandler`, applied by `LoggedToolRegistrar`); a cancellation arriving once the tool has ended changes nothing. A cancelled call, however it was cancelled, appears in the server log as `cancelled`. A cancelled download stops at once and deletes its partial file or pending MediaStore entry
- **Framework**: Ktor Server (async, coroutine-based)
- **Authentication**: Global Application-level `McpAuthPlugin` enforcing combined (dual-accept) auth on `/mcp`: a request is authorized when it presents the static bearer token (`Authorization: Bearer <token>`) OR a valid issued OAuth access token. Two independent toggles control it — `bearer_token_enabled` (default true) and `oauth_enabled` (default true). Authentication is required iff at least one is enabled; with BOTH disabled the server is OPEN (explicit, allowed — the UI warns and confirms). Clearing the bearer token while `bearer_token_enabled=true` does NOT open the server: it fails CLOSED (401) until a token is set or bearer is disabled. The `/health` endpoint, the `/.well-known/` namespace, the unauthenticated OAuth endpoints (`/register`, `/authorize`, `/authorize/status`, `/token`), and the `/s/` capability route are excluded from auth. A 401 carries `WWW-Authenticate: Bearer resource_metadata="…/.well-known/oauth-protected-resource/mcp"` ONLY when OAuth is enabled.

#### OAuth 2.1 Authorization Server (self-contained)
The app is its own OAuth Authorization Server and Resource Server, so Claude.ai / Claude Desktop, ChatGPT and Gemini custom connectors (which speak only OAuth 2.1 + PKCE) can connect. Because the app both mints and verifies tokens, they are HS256-signed with a device-held secret (no JWKS).
- **Endpoints** (all unauthenticated, mounted only when `oauth_enabled`): `GET /.well-known/oauth-protected-resource` (and path-suffixed `…/mcp`), `GET /.well-known/oauth-authorization-server` (+ `openid-configuration` + path-suffixed alias), `POST /register` (RFC 7591 DCR), `GET /authorize` (+ `GET /authorize/status` poll), `POST /token`.
- **App table** (`OAuthConnectors.ALL`): one entry per app with its hosted callbacks and its CIMD document domains, so the redirect allowlist and the CIMD domains always come from the same list: Claude (`claude.ai`), ChatGPT (`chatgpt.com`), Kimi (`kimi.com`), Gemini (callbacks only, no document domain), and the loopback apps Claude Code (`claude.ai`), Codex (`chatgpt.com`) and VS Code (`vscode.dev`). A new app is added there, after checking what it really sends. VS Code's browser callback `https://vscode.dev/redirect` is not accepted: it is a relay that forwards to hosts others control (`<name>.github.dev`, `localhost`).
- **Redirect allowlist** (closed, `OAuthPolicy.isAllowedRedirectUri`, from the app table). `/register` refuses the whole request when any URI is outside it. `/authorize` refuses a `redirect_uri` that is not registered for the client or is outside it.
  - Exact URIs: `https://claude.ai/api/mcp/auth_callback`, `https://chatgpt.com/connector_platform_oauth_redirect` and `https://www.kimi.com/mcp-oauth-callback`.
  - ChatGPT callback-id callbacks: `https://chatgpt.com/connector/oauth/<id>`, where the id is one or more base64url characters (`A-Z a-z 0-9 _ -`; 12 on a real device, length not documented by OpenAI). The raw authority must be exactly `chatgpt.com`, so userinfo and any port (even an empty one) are refused, and so are a query, a fragment, extra path segments, dot segments and percent-encoding.
  - Gemini's six callbacks: `https://oauth-redirect{,-sandbox,-test}.googleusercontent.com/{r,a}/user_bound_custom-mcp-<24 lowercase hex>`. The raw authority must be exactly one of the three hosts, so userinfo and any port (even an empty one) are refused, and so are a query and a fragment. Only this id shape passes, because the same Google relay delivers codes to any Google developer project under `/r/<project-id>`.
  - Loopback for local clients: `http`, host exactly `localhost`, `127.0.0.1` or `[::1]`. Port, userinfo, path, query and fragment are not checked.
- **Client ID Metadata Documents** (CIMD, a SHOULD in the MCP authorization spec 2026-07-28, which deprecates DCR; draft-ietf-oauth-client-id-metadata-document): the AS metadata sets `client_id_metadata_document_supported: true` next to `registration_endpoint`. Claude, Claude Code, ChatGPT, Codex and VS Code then send an HTTPS URL as `client_id`; Gemini keeps using DCR (Google requires `registration_endpoint`), and Kimi does not document which one it uses (its table entry covers a document on `kimi.com` too).
  - The URL (`OAuthPolicy.metadataDocumentHost`) must be `https`, with a raw authority that is a lowercase host name under a document domain of the app table (the domain or a subdomain; no userinfo, no port, no trailing dot), a path other than `/` without dot segments or percent-encoding, and no query or fragment. It is never normalized.
  - `/authorize` downloads it on every login, with no cache (`OkHttpOAuthHttpFetcher`): `Accept: application/json`, 200 only, no redirects followed, at most 5 KB, 5 s for the whole call (the address lookup included, given up when it stalls), no proxy, and only to public addresses (`PublicAddresses`: the RFC 6890 special-use IPv4 blocks are refused except the benchmarking range `198.18.0.0/15`, where fake-IP VPN apps answer DNS; IPv6 must be global unicast outside its special-purpose blocks; an IPv4-mapped or NAT64 (`64:ff9b::/96`) address is judged by the IPv4 address it carries; IP-literal hosts are refused). A failed download is logged with its reason (`HTTP 403`, `larger than 5120 bytes`, `timed out`, `<host> has no public address`...).
  - The document (`ClientMetadataDocuments.parse`) must be JSON served as `application/json` or `application/*+json`, with `client_id` exactly the URL, a `client_name`, `redirect_uris`, `grant_types`/`response_types` allowing the code flow when present, `none` among its token endpoint auth methods (the plural field first, else the singular one) and no client secret. The `redirect_uri` must be listed in it (loopback with any port, RFC 8252) and be a hosted callback of an app owning that domain, or loopback when such an app uses loopback: a document on `claude.ai` can only send codes to Claude's callback or to loopback.
  - Any refusal answers the error page (never a redirect to the client) and logs `OAuth client metadata document refused (<client_id>): <reason>`, so a new app's real document can be checked.
  - The client is named by its `client_name` (a CIMD document must have one). The approval screen and the consent page show the redirect host below it, and warn when a CIMD client's document domain differs from its redirect domain (compared at domain level with the app table's domains, so `kimi.com` and `www.kimi.com` match). A loopback redirect shows only its own warning instead. With the current app table the domain warning never fires; it guards future entries.
- **Issuer identification** (RFC 9207, a SHOULD in the MCP authorization spec): the AS metadata sets `authorization_response_iss_parameter_supported: true`, and every redirect to the client (the code, which `/authorize/status` returns to the consent page, and each `/authorize` error) carries `iss` = the metadata `issuer`, the effective base URL (the public URL override, or the one derived from the request). Clients compare it as an exact string. With it, ChatGPT uses its fixed `connector_platform_oauth_redirect` callback for new connections; its callback-id callbacks stay allowed for existing ones.
- **Tokens**: access JWT TTL 24h, refresh JWT TTL 90d, authorization code TTL 60s. Both access and refresh carry `aud` = the canonical resource (`<base>/mcp`) and a `client_id` claim, and for a CIMD client a `connection_id` claim. The signing secret is generated once (SecureRandom, base64url) and persisted in DataStore (`jwt_signing_secret`).
- **Approval**: on-device number-match — `/authorize` shows a 2-digit code and registers a pending approval (5-minute window); the user approves in-app (heads-up notification → approval screen) and `/authorize/status` polls the result. When the redirect is loopback (DCR or CIMD), the approval screen and the consent page warn that the access goes to an app on the computer where the login page is open (MCP authorization spec, localhost redirect risks).
- **Client registry**: persisted in a dedicated DataStore (`oauth_clients`), capped at 20 (eviction prefers clients that never completed a token grant, protecting approved clients from registration spam; evicting an approved client is logged). A DCR client is one row per registration with one refresh jti. A CIMD client id is shared by every connection of that app, so it is ONE row (created at its first token grant) holding its connections, each with its own refresh jti; beyond 10 the least recently used one is dropped. Revoking a client immediately invalidates its tokens (for CIMD, every connection's). `/mcp` validates signature + exp + `aud` + the client still being registered (instant revocation) and, for CIMD, the connection still existing, and updates last-used (debounced).
- **Client logos** (`OAuthPolicy.displayLogoUri`): a logo is used only when it is `https` on a host name (`LogoUrlPolicy.isSafeLogoUrl`: never an IP literal, because OkHttp connects to an IP literal without asking its DNS, and never `localhost`); a CIMD document's `logo_uri` then is used (its document comes from the app's own domain); a DCR client's only when its host is under a document domain of the app table, because the phone downloading a logo the client chose would tell that server the phone's real address. Otherwise the favicon of the host that identifies the client: the document host for CIMD (its redirect may be loopback), the redirect host for DCR; null (initials) for loopback or private hosts. `/authorize` resolves this icon URL once: the approval screen shows it, and the client row keeps it when the code is redeemed (`OAuthClient.iconUrl`), so the connected clients list shows exactly what the approval showed; a client approved before this has no icon until its next approval. The initials show only while no icon has loaded, a loaded icon sits on a light disc, and the in-app image loaders use the downloads' guard (public addresses only, no proxy, no redirects). The consent page embeds the logo the phone downloaded as a `data:` URI (`ConsentLogo`: PNG, JPEG, GIF or WebP by their first bytes, at most 256 KB, through the same guarded download), so the browser never contacts the logo's server; it falls back to the favicon link.
- **Public base URL**: every absolute URL (OAuth metadata, `aud`, share links) is derived from the request (`X-Forwarded-Host`, then `Host`, then the HTTP/2 `:authority`, + `X-Forwarded-Proto`), or pinned by the optional `public_url_override` setting (empty = auto-detect; also adb-configurable). The same host MUST give the same URL on every HTTP version: `/authorize` compares `resource` with this URL and answers `invalid_target` on any difference, and a client can read the metadata on one version and open `/authorize` on the other.
- **HTTP/2 `:authority` comes from a Ktor internal class**: HTTP/2 normally carries `:authority` instead of `Host`, and Ktor offers no public way to read it. `request.headers` leaves pseudo-headers out, and `request.port()` and the deprecated `local.port` answer the local socket's port when `:authority` names none, so a client that named no port and one that named that very port look the same. On the free E2E tunnel that put the random loopback port in the URL, and through a router forwarding 443 to the main HTTPS listener the phone's own port. `Http2RequestAuthority` therefore reads `:authority` from `NettyHttp2ApplicationRequest`: `internal` in Kotlin but public in bytecode, so the Kotlin compiler refuses it and javac does not, which is why that one file is Java. `captureHttp2Authority` calls it in the first pipeline phase on every listener, because routes see a wrapper request, and saves the value on the call.
  - **Ktor updates: this may break, and it MUST be fixed, NOT discarded.** A Ktor update may rename or move that class or `getNettyHeaders()`, which fails the build at `Http2RequestAuthority.java`, or change what they return, which fails the `:authority` tests in `McpServerListenersTest` and `McpServerTunnelListenerTest`. You MUST then find how the new Ktor exposes `:authority` and read it from there. You MUST NOT remove this code, fall back to `request.port()` or turn HTTP/2 off to get past it: that brings the wrong URL back, and OAuth clients such as ChatGPT fail with `invalid_target`. If a Ktor release adds a public way to read `:authority`, move to it and delete the Java file.
- **Client address**: `clientIp()` gives the address on the approval screen, the location looked up from it, and the address in the OAuth and auth failure logs, so it MUST NOT come from anything a remote client can set. Each listener states what it trusts (`ClientIpSource`), and headers count only from a loopback peer, because a tunnel's own process connects over loopback and any other peer is the client itself. A forwarded value that is not an IP literal is ignored. Measured through a real Cloudflare quick tunnel and real ngrok, each header alone, on HTTP/1.1 and HTTP/2: Cloudflare refuses a client sending `CF-Connecting-IP` (`403`, error 1000) and otherwise sets the real one, so that header is trusted, while its `X-Forwarded-For` keeps a client's value first and is not read; ngrok passes on the `CF-Connecting-IP`, `True-Client-IP` and `X-Forwarded-For` a client sends, and adds the real address as a separate last `X-Forwarded-For` line, so only that last value is trusted. A Cloudflare token tunnel gets the same trust but was not measured, for lack of a token: Cloudflare's documentation lists a `CF-Connecting-IP` header in a request as a cause of error 1000 without limiting it to quick tunnels. The free tunnel's listener trusts no header, because nothing on the way sets or strips one and its peer is always `127.0.0.1`. Its address is `client_addr` from the `OPEN` frame (tunneld PROTOCOL.md section 4), which the relay sends on the control connection where no client can touch it: `ArcTunnelOpenHandler` holds it against the splice's local socket port for as long as the splice lives (`TunnelClientAddresses`), and a request looks it up by its remote port. A connection with none, such as an app on the phone reaching that listener directly, even from the port of a live splice on another loopback address, reports no address, and the approval screen hides the row. Measured on a real phone through production, all four entry nodes of one name, on HTTP/1.1 and HTTP/2: the real address arrives and spoofed headers are ignored. The relay could lie, so the address stays informational and never drives a security decision. Anything else uses the socket peer: the HTTPS main listener, any listener with no tunnel on, and the plain main listener with the free tunnel on. A reverse proxy the user runs themselves is not trusted, so the address shown is the proxy's. A client that reaches loopback itself (an app on the phone, `adb forward`) can still set the header while a Cloudflare or ngrok tunnel is on.
- **Content-Type**: `application/json`
- **Compatibility**: Standard MCP clients (`mcp-remote`, Claude Desktop, etc.) can connect via the standard `/mcp` endpoint

### Error Handling

Tool errors are returned as `CallToolResult(isError = true)` with an error message in `TextContent`, following the standard MCP SDK pattern. The SDK handles protocol-level errors (parse errors, invalid requests) automatically. Custom JSON-RPC error codes (`-32001` to `-32004`) are no longer exposed to clients — the server catches `McpToolException` subtypes and wraps them as tool-level error results.

### Authentication

- Every request must include `Authorization: Bearer <token>` header
- Token is validated by `BearerTokenAuth` Application-level plugin (constant-time comparison to prevent timing attacks)
- Invalid/missing token returns `401 Unauthorized`
- Token is stored in DataStore, configurable via UI

---

## MCP Tools Specification

The MCP server exposes 98 tools across 19 categories, 97 of them by default (`android_wake_screen` is off until the user turns it on). For the parameters of every tool, usage examples, and implementation notes, see [the tool reference](../tools/overview.md).

> **Tool Naming Convention**: All tool names are prefixed with `android_` by default (e.g., `android_tap`, `android_find_nodes`). When a device slug is configured (e.g., `pixel7`), the prefix becomes `android_pixel7_` (e.g., `android_pixel7_tap`). See [the tool reference](../tools/overview.md) for details.

### 1. Screen Introspection Tools (2 tools)

| Tool | Description | Parameters | Output |
|------|-------------|------------|--------|
| `android_get_screen_state` | Returns consolidated screen state: app info, screen dimensions, and a compact filtered flat TSV list of UI nodes | `include_screenshot` (boolean, optional, default false), `annotate` (boolean, optional, default true; false = plain, still privacy-masked screenshot), `cursor` (string, optional), `include_offscreen` (boolean, optional, default true), `include_hierarchy` (boolean, optional, default true) | `TextContent` with compact TSV (text/desc truncated to 100 chars, comma-separated abbreviated flags with on/off visibility). Optionally includes `ImageContent` with a low-resolution JPEG screenshot (700px max), annotated with red bounding boxes and node ID labels unless `annotate=false`. |
| `android_get_node_screenshots` | One JPEG per given node (max 700px, quality 80, no padding), cropped from a full-resolution screenshot and Privacy Mode masked; images in request order | `node_ids` (array of 1 to 100 strings, no duplicates), `allow_scroll` (boolean, optional, default false: nothing moves, off-screen nodes get no image and cut ones are captured as shown and marked partial; true: the app is scrolled to capture nodes whole, a node longer than its container in up to 3 overlapping parts, node ids change) | One `TextContent` (untrusted content warning, a note when the app was scrolled, one line per requested id saying which image(s) it got or why none; image numbers count the images only, from 1), then one `ImageContent` per image |

**Error**: Returns `CallToolResult(isError = true)` if accessibility permission not granted or screen capture not available.

**Note**: `android_get_screen_state` returns a filtered flat TSV list — structural-only nodes (no text, no contentDescription, no resourceId, not interactive, no labelled accessibility actions) are omitted. Each window section lists the labels of its listed nodes' accessibility actions under `Nodes with actions:` (`* <node_id>: <label>¦<label>`, custom actions and labelled standard ones, leaving out those that take arguments), the only way to reach controls some apps expose as actions of one node; `android_find_nodes` (`actions`) and `android_get_node_details` (`actions` column) carry them too, and Privacy Mode redacts them like text. Text and contentDescription are truncated to 100 characters; use `android_get_node_details` to retrieve full values. Flags use comma-separated abbreviations with a legend in the TSV notes. When screenshot is included, it is annotated with red bounding boxes and node ID labels for on-screen nodes, unless `annotate=false`. `include_offscreen=false` leaves out nodes that are not on screen and `include_hierarchy=false` leaves out the `hierarchy:` section; both are fixed by the fresh capture and kept by its cursor pages. Screenshots are spaced at least 334 ms apart (Android rejects requests 333 ms or less apart).

### 2. Touch Action Tools (5 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_tap` | Single tap at coordinates | `x` (number), `y` (number) | — |
| `android_long_press` | Long press at coordinates | `x` (number), `y` (number) | `duration` (number, ms, default 1000) |
| `android_double_tap` | Double tap at coordinates | `x` (number), `y` (number) | — |
| `android_swipe` | Swipe from point A to B | `x1`, `y1`, `x2`, `y2` (all number) | `duration` (number, ms, default 300) |
| `android_scroll` | Scroll in direction | `direction` (string: up/down/left/right) | `amount` (string: small/medium/large, default medium), `variance` (number: 0-20, default 5) |

**Errors**: Returns `CallToolResult(isError = true)` if accessibility not enabled or action execution failed.

### 3. Node Action Tools (7 tools)

"Target" = exactly one of `node_id` (string) or a selector: `by` (string: text/content_desc/resource_id/class_name) + `value` (string), optional `exact_match` (boolean, default false). A selector is resolved in the tool's own fresh screen read among on-screen nodes (`android_scroll_to_node`: on- and off-screen); more than one match returns an untrusted `isError` result listing up to 5 candidates, never a guess.

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_find_nodes` | Find UI nodes by criteria | `by` (string: text/content_desc/resource_id/class_name), `value` (string) | `exact_match` (boolean, default false), `visible_only` (boolean, default false) |
| `android_click_node` | Click an accessibility node | Target | — |
| `android_long_click_node` | Long-click an accessibility node | Target | — |
| `android_perform_node_action` | Perform one of a node's labelled accessibility actions by its label as listed (controls some apps expose only as actions of one node, e.g. Reddit's vote bar); exact, case-sensitive, first match; with Privacy Mode on, matched against the redacted labels | Target, `action` (string) | — |
| `android_tap_node` | Gesture-based tap at a random point within node bounds (unlike `android_click_node`, which uses ACTION_CLICK) | Target | `inset_percentage` (number: 0.0-45.0, default 5.0) |
| `android_scroll_to_node` | Scroll the nearest scrollable ancestor in the given direction until the node is visible (up to 5 scrolls, stops early when it does not scroll further), re-finding it after each scroll; returns its current ID | Target, `direction` (string: up/down/left/right) | — |
| `android_scroll_node` | Scroll a scrollable node once in a direction | Target, `direction` (string: up/down/left/right) | — |

**Errors**: Returns `CallToolResult(isError = true)` if node not found (ID invalid or stale, or no selector match), the selector is ambiguous, or the node does not support the action (for `android_perform_node_action`: lists no action with that label, listing the ones it has, or no longer offers it on the live node). `android_find_nodes` returns empty array (not error) when no matches found.

### 4. Text Input Tools (5 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_type_append_text` | Type text at end of field via InputConnection | Target (see Node Action Tools), `text` (string) | `typing_speed` (int, ms, default 250), `typing_speed_variance` (int, ms, default 50) |
| `android_type_insert_text` | Type text at specific position via InputConnection | Target, `text` (string), `offset` (int) | `typing_speed` (int, ms, default 250), `typing_speed_variance` (int, ms, default 50) |
| `android_type_replace_text` | Find and replace text in field via InputConnection | Target, `search` (string), `new_text` (string) | `typing_speed` (int, ms, default 250), `typing_speed_variance` (int, ms, default 50) |
| `android_type_clear_text` | Clear all text from field via select-all + delete | Target | — |
| `android_press_key` | Press a specific key | `key` (string: ENTER/BACK/DEL/HOME/TAB/SPACE) | — |

### 5. System Action Tools (8 tools)

| Tool | Description | Parameters |
|------|-------------|------------|
| `android_press_back` | Press back button | None |
| `android_press_home` | Navigate to home screen | None |
| `android_press_recents` | Open recent apps | None |
| `android_open_notifications` | Pull down notification shade | None |
| `android_open_quick_settings` | Open quick settings panel | None |
| `android_lock_screen` | Lock the screen | None |
| `android_wake_screen` | Turn the screen on, dismissing the lock screen only when Android asks for no credentials (off by default) | None |
| `android_dismiss_keyboard` | Dismiss the on-screen soft keyboard if open | None |

### 6. Gesture Tools (2 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_pinch` | Pinch-to-zoom gesture | `center_x` (number), `center_y` (number), `scale` (number: >1 zoom in, <1 zoom out) | `duration` (number, ms, default 300) |
| `android_custom_gesture` | Multi-touch gesture from path points | `paths` (array of arrays of {x, y, time} objects) | — |

### 7. Utility Tools (5 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_get_clipboard` | Get current clipboard content | — | — |
| `android_set_clipboard` | Set clipboard content | `text` (string) | — |
| `android_wait_for_node` | Wait until node appears | `by` (string), `value` (string), `timeout` (number, ms, 1-30000) | — |
| `android_wait_for_idle` | Wait for UI to become idle | `timeout` (number, ms, 1-30000) | — |
| `android_get_node_details` | Get full untruncated text/desc, the password-field flag and the accessibility action labels by node_ids | `node_ids` (array of strings) | — |

**Timeout behavior**: Both `android_wait_for_node` and `android_wait_for_idle` require a mandatory `timeout` parameter (max 30000ms). On timeout, they return a non-error `CallToolResult` with an informational message (not an error).

### 8. File Tools (8 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_list_storage_locations` | List user-added storage locations with metadata | — | — |
| `android_list_files` | List files/directories in a storage location | `location_id` (string) | `path` (string, default ""), `offset` (int, default 0), `limit` (int, default 200, max 200) |
| `android_read_file` | Read text file with line-based pagination | `location_id` (string), `path` (string) | `offset` (int, 1-based line number, default 1), `limit` (int, default 200, max 200) |
| `android_write_file` | Write/create text file (creates parents, overwrites) | `location_id` (string), `path` (string), `content` (string) | — |
| `android_append_file` | Append to text file (tries native "wa" mode) | `location_id` (string), `path` (string), `content` (string) | — |
| `android_file_replace` | Literal string replacement in text file | `location_id` (string), `path` (string), `old_string` (string), `new_string` (string) | `replace_all` (boolean, default false) |
| `android_download_from_url` | Download file from URL to storage location | `location_id` (string), `path` (string), `url` (string) | — |
| `android_delete_file` | Delete a single file (not directories) | `location_id` (string), `path` (string) | — |

**Virtual path system**: All file tools use virtual paths: `{location_id}/{relative_path}` where `location_id` is `{authority}/{treeDocumentId}`. The location must be added by the user via the UI before file operations can be performed.

**File size limit**: All file operations are subject to the configurable file size limit (default 50 MB, range 1-500 MB). Stored in `ServerConfig.fileSizeLimitMb`.

**Encoding**: All text operations use UTF-8.

**Errors**: Returns `CallToolResult(isError = true)` if location not found, file not found, file exceeds size limit, or operation fails. `android_append_file` returns a hint to use `android_write_file` if the storage provider does not support append mode. `android_download_from_url` returns an error if HTTP downloads are disabled and the URL is HTTP, if "Block Local Network Downloads" is enabled and a connection targets a local network address, or if the download times out.

### 9. App Management Tools (3 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_open_app` | Launch an application by package ID | `package_id` (string) | — |
| `android_list_apps` | List installed applications with filtering | — | `filter` (string: all/user/system, default "all"), `name_query` (string) |
| `android_close_app` | Kill a background application process | `package_id` (string) | — |

**Errors**: `android_open_app` returns `CallToolResult(isError = true)` if the app is not installed or has no launchable activity. `android_close_app` only affects background processes — for foreground apps, use `android_press_home` first to send the app to the background. `android_list_apps` requires the `QUERY_ALL_PACKAGES` permission. `android_close_app` requires the `KILL_BACKGROUND_PROCESSES` permission.

**App list permission**: some phones have a runtime permission of their own for the installed app list (`AppListPermissions` in `utils/`): `com.android.permission.GET_INSTALLED_APPS` when it is a dangerous permission or `Settings.Secure` `oem_installed_apps_runtime_permission_enable` is `1`, otherwise Samsung's `com.samsung.android.permission.GET_APP_LIST` when it is a dangerous permission, and none on every other phone. Where there is one, `android_list_apps` is registered only while it is granted (`OptionalToolPermission.APP_LIST`, granted where there is none), fails with an error ending with `App list permission is not granted` when it is revoked while the server runs, and `android_open_app` adds `The app list permission is not granted, so Android may hide this app.` to its failure, while Settings, Permissions shows an Installed app list row only on those phones.

### 10. Camera Tools (6 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_list_cameras` | List all available cameras with capabilities | — | — |
| `android_list_camera_photo_resolutions` | List supported photo resolutions for a camera | `camera_id` (string) | — |
| `android_list_camera_video_resolutions` | List supported video resolutions for a camera | `camera_id` (string) | — |
| `android_take_camera_photo` | Capture a photo and return as base64 JPEG (max 1920x1080) | `camera_id` (string) | `resolution` (string, WIDTHxHEIGHT), `quality` (int, 1-100, default 80), `flash_mode` (string: off/on/auto, default auto) |
| `android_save_camera_photo` | Capture a photo and save to storage location | `camera_id` (string), `location_id` (string), `path` (string) | `resolution` (string, WIDTHxHEIGHT), `quality` (int, 1-100, default 80), `flash_mode` (string: off/on/auto, default auto) |
| `android_save_camera_video` | Record video and save to storage (max 30s), returns thumbnail | `camera_id` (string), `location_id` (string), `path` (string), `duration` (int, 1-30) | `resolution` (string, WIDTHxHEIGHT), `audio` (boolean, default true), `flash_mode` (string: off/on/auto, default auto) |

**Errors**: All camera tools return `McpToolException.PermissionDenied` if CAMERA permission is not granted. `android_save_camera_video` also requires RECORD_AUDIO permission when audio is enabled. Save tools delegate write permission checks to `FileOperationProvider.createFileUri()`. Invalid parameters (resolution format, quality range, duration range, flash mode) return `McpToolException.InvalidParams`.

### 11. Intent Tools (2 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_send_intent` | Send an Android intent (activity, broadcast, or service) | `type` (string: activity/broadcast/service) | `action` (string), `data` (string), `component` (string, package/class), `package` (string, target package / setPackage), `extras` (object), `extras_types` (object), `flags` (string[]) |
| `android_open_uri` | Open a URI using ACTION_VIEW | `uri` (string) | `package_name` (string), `mime_type` (string) |

**Extras type inference**: String values → `String`, integers fitting Int range → `Int`, integers exceeding Int range → `Long`, decimals → `Double`, booleans → `Boolean`, string arrays → `StringArrayList`. Use `extras_types` to override (supported: `"string"`, `"int"`, `"long"`, `"float"`, `"double"`, `"boolean"`).

**Flags**: Resolved dynamically via `Intent::class.java.fields` reflection. `FLAG_ACTIVITY_NEW_TASK` auto-added for `type = "activity"`.

**Errors**: Invalid type/component/flag → `McpToolException.InvalidParams`. No handler found / permission denied / background start restriction → `McpToolException.ActionFailed` with sanitized message. A permission denial is explained by `IntentDenialExplainer` from Android's `SecurityException`: the permission the target requires (only one Android knows, never the exception's own text, which carries process and uid details) with its cause, from its protection level and whether the app declares and holds it: a normal permission the app does not declare (likely an app bug, with the GitHub issues link), a runtime permission declared but not granted (grant it in Settings, Permissions), a runtime permission not requested (ask for it on the GitHub issues), a signature or internal permission (no app can hold it); a component that is not exported and a broadcast only the system may send have their own text; anything else keeps the generic text.

### 12. Notification Tools (6 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_notification_list` | List active notifications with structured data | — | `package_name`, `limit` |
| `android_notification_open` | Open/tap a notification | `notification_id` | — |
| `android_notification_dismiss` | Dismiss a notification | `notification_id` | — |
| `android_notification_snooze` | Snooze a notification for a duration | `notification_id`, `duration_ms` | — |
| `android_notification_action` | Execute a notification action button | `action_id` | — |
| `android_notification_reply` | Reply to a notification with text | `action_id`, `text` | — |

**Permission**: Requires "Notification Listener" special permission (Settings > Apps > Special app access > Notification access). This is NOT a runtime permission — the user must manually enable it in Settings.

**ID scheme**: `notification_id` = 6 hex chars (SHA-256 hash of notification key), `action_id` = 6 hex chars (SHA-256 hash of notification key + "::" + action index). Both returned by `android_notification_list`.

**Errors**: All tools return `McpToolException.PermissionDenied` if notification listener is not enabled. ID-based tools return `McpToolException.ActionFailed` if the notification/action is not found. `android_notification_snooze` validates `duration_ms` (positive, max 604800000 = 7 days).

### 13. Location Tools (1 tool)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_get_location` | Get current location (coordinates, accuracy, reverse-geocoded street address) | — | `fresh_fix` (boolean, default false: request a fresh GPS fix instead of last known location) |

**Permission**: Requires `ACCESS_FINE_LOCATION` runtime permission. `fresh_fix` may take up to 10 seconds and can be force-disabled by the user via the MCP Tools settings toggle.

**Errors**: Returns `McpToolException.PermissionDenied` if location permission not granted. Returns `McpToolException.ActionFailed` if location services are unavailable, no last known location exists, or the fresh fix times out (10 seconds).

### 14. Sharing Tools (2 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_get_shared_content` | Return and clear items shared to the app via the Android Share sheet (read-once inbox) | — | — |
| `android_share_file_via_web` | Expose a device file as a temporary capability URL | `location_id` (string), `path` (string) | — |

**Capability URLs**: Random single-purpose token, expires after 1 hour, multiple fetches allowed, served from memory (total in-memory budget 64 MB). `android_share_file_via_web` is limited to the smaller of the configured file size limit and 64 MB.

**Errors**: `android_get_shared_content` has no specific errors — an empty inbox is a normal (non-error) response. `android_share_file_via_web` returns `McpToolException.InvalidParams` for missing/invalid `location_id` or `path`, and `McpToolException.ActionFailed` if the file is not found, the location is not authorized, or the file exceeds the size limit.

### 15. Shell Tools (5 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_shell_exec` | Run a command with `/system/bin/sh -c` and wait for it, at most the foreground limit; then it continues in the background | `command` (string), `workdir` (string, absolute) | `envs` (object of strings), `elevated` (boolean, default false), `justification` (string, required when elevated) |
| `android_shell_start` | Start a command in the background and return its `process_id` | `command`, `workdir` | `envs`, `elevated`, `justification`, `timeout_minutes` (integer, default and maximum from the settings) |
| `android_shell_output` | Read a process's output from an offset, with its state and exit code | `process_id` (integer) | `offset` (integer, default 0), `wait_seconds` (integer, default 0) |
| `android_shell_kill` | Stop a process and its process group | `process_id` (integer) | — |
| `android_shell_list` | List running and kept finished processes | — | — |

**Model**: one command per call, no persistent shell, no PTY, stdin closed, stdout and stderr combined; leftovers in the process group are stopped when a command exits; scratch folder `<external cache>/shell`, emptied at every server start (entries the app cannot delete stay), `noexec`. Elevated commands (off by default) run through Shizuku, else `su`, after the blocklist, auto-allow, allowlist or an approval on the phone; every elevated command is logged. Shell tools are outside Privacy Mode; results carry the untrusted-content warning. Normal commands run as the app user and can change the app's own settings and use any `su` grant or Shizuku access the app holds; a client with the notification, accessibility or intent tools can approve its own elevation request (both by design, see [the shell tool reference](../tools/shell.md#security)).

**Errors**: `McpToolException.InvalidParams` for invalid parameters, an unknown `process_id` or an offset outside the output; `McpToolException.PermissionDenied` for blocklist, elevation and approval refusals and when no elevated backend is usable; `McpToolException.ActionFailed` for the running limit, a stopped server and a command that could not start.

### 16. Contacts Tools (10 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_list_contact_accounts` | List the contacts accounts with their `account_id`, and whether each is local and writable | — | — |
| `android_search_contacts` | Find contacts by name, nickname, e-mail, phone, organization, address, note or IM (blank: everyone), sorted by name, paged | — | `query` (string), `limit` (int, 1-200, default 50), `offset` (int, default 0) |
| `android_get_contact` | A contact with all its parts (one per account) and their entries and groups | `contact_id` (int) | `include_photo` (boolean, default false) |
| `android_create_contact` | Create a contact in a writable account | `account_id` (string), `idempotency_key` (string) | `name`, `note` (objects), `nicknames`, `phones`, `emails`, `addresses`, `organizations`, `events`, `websites`, `ims`, `relations` (arrays), `starred` (boolean), `group_ids` (int[]) |
| `android_update_contact` | Apply operations (`add_<kind>`, `remove_entry`, `set_name`, `set_note`, `set_starred`, `add_to_group`, `remove_from_group`) together or not at all | `contact_id` (int), `idempotency_key` (string), `operations` (array, at least 1) | `account_id` (string) |
| `android_delete_contact` | Delete the whole contact, all its parts | `contact_id` (int), `confirm` (boolean `true`) | — |
| `android_list_contact_groups` | List the contact groups (labels) not deleted | — | `account_id` (string) |
| `android_create_contact_group` | Create a group in a writable account | `account_id` (string), `title` (string), `idempotency_key` (string) | — |
| `android_rename_contact_group` | Rename a group that is not a system group | `group_id` (int), `title` (string) | — |
| `android_delete_contact_group` | Delete a group (its contacts stay) | `group_id` (int), `confirm` (boolean `true`) | — |

**Permission**: `READ_CONTACTS` and `WRITE_CONTACTS` (runtime, both); the tools are registered only while both are granted.

**Model**: a contact is made of parts, one per account (Google, the phone's local account, apps, the SIM). Writable are the local accounts and, with an authenticator and a contacts sync adapter, Google, Exchange, Samsung without contacts XML and any type whose contacts XML has an `EditSchema` (the Contacts app's rule); parts with a `DATA_SET` and every other account are read-only, and the tools never change them except deleting or starring the whole contact. The add operations, `set_name`, `set_note` and `add_to_group` write to the target part: the contact's part in `account_id` (a new part linked to the contact when it has none there), else its only writable part. Each call is one batch without the sync adapter flag, so the account's sync adapter uploads it. Writes take `confirm` (deletes) or `idempotency_key` (creates and update; a retry with the same key returns the first result, kept in memory for 24 h). Known placeholders in string arguments become their values. With Privacy Mode on, `[REDACTED:…]` and unknown placeholders are refused, values are pseudonymized or redacted by their category (structured values need no model), and event dates and photos are returned unchanged; search finds the same contacts as with Privacy Mode off. With Privacy Mode off, no placeholder is refused and no value is redacted. See [the contacts tool reference](../tools/contacts.md).

**Errors**: `McpToolException.InvalidParams` for invalid parameters (named by path, never with a value), read-only targets, a refused `confirm` or key and too large changes; `McpToolException.PermissionDenied` without the permissions; `McpToolException.ActionFailed` for unknown ids, provider failures, including an unknown outcome, which tells the agent to check and retry with a new key, and joining a Google group that Google does not have yet (`add_to_group`, `group_ids`).

### 17. Calls Tools (8 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_list_phone_accounts` | List the SIMs that can place calls: `account_id`, `sim_slot`, `display_name`, `carrier_name`, `default_for_calls` | — | — |
| `android_get_sim_phone_numbers` | Each SIM's own number (`null` when Android does not expose it) | `confirm` (boolean `true`) | — |
| `android_get_call_state` | `ringing`, `in_call` or `idle`, with the SIM, the caller's number while ringing and its contact | — | — |
| `android_place_call` | Call a number as given; `dialing`, or `requested` with a hint when a call was already in progress (at once) or no call started within 3 s | `number` (string), `idempotency_key` (string), `confirm` (boolean `true`) | `account_id` (int), `speaker` (boolean, default false) |
| `android_answer_call` | Answer the ringing call; `answered`, or `requested` with a hint | `confirm` (boolean `true`) | — |
| `android_reject_call` | Reject the ringing call; refused while another call is in progress | `confirm` (boolean `true`) | — |
| `android_end_call` | End the call in progress; refused while a call rings | `confirm` (boolean `true`) | — |
| `android_search_call_log` | Search the call log, newest first, paged, with each call's contact | — | `number` (string), `types` (string[]), `from`, `to` (ISO-8601 with offset), `limit` (int, 1-200, default 50), `offset` (int, default 0) |

**Permission**: `READ_PHONE_STATE`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `READ_CALL_LOG` and `READ_PHONE_NUMBERS` (runtime, all five); the tools are registered only while all five are granted. Without `FEATURE_TELEPHONY_CALLING` only `android_search_call_log` is registered.

**Model**: the state is read per SIM (`getCallStateForSubscription`), so it covers SIM calls only. `android_answer_call`, `android_reject_call` and `android_end_call` use the deprecated `TelecomManager.acceptRingingCall` and `endCall`, the only way without the default dialer role; `android_reject_call` is refused during call waiting, as Android would end the active call. `android_place_call` takes an `idempotency_key` like the contacts writes. The call log is queried only through its filter URI and fixed conditions on numbers (type codes, dates, row ids), with no selection arguments: the filter URI binds its own number after the caller's arguments, which would shift them. With Privacy Mode on, numbers are Phone numbers and contact names follow the contacts rule; the SIM fields and the own number are returned unchanged. With Privacy Mode off, nothing is processed. See [the calls tool reference](../tools/calls.md).

**Errors**: `McpToolException.InvalidParams` for invalid parameters and a refused `confirm` or key; `McpToolException.PermissionDenied` without the permissions; `McpToolException.ActionFailed` for an unknown `account_id`, a call action in the wrong state, Android refusing or not doing the action, and an unreadable call log.

### 18. Calendar Tools (10 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_list_calendars` | List the calendars: `calendar_id`, names, account, `local`, `writable`, `visible`, `primary`, `color` | — | `include_hidden` (boolean, default false) |
| `android_create_calendar` | Create a local calendar, on the phone only | `display_name` (string), `idempotency_key` (string) | `color` (`#RRGGBB`) |
| `android_update_calendar` | Rename or recolor a local calendar, show or hide any calendar | `calendar_id` (int), at least one optional param | `display_name` (string), `color` (`#RRGGBB`), `visible` (boolean) |
| `android_delete_calendar` | Delete a local calendar with its events | `calendar_id` (int), `confirm` (boolean `true`) | — |
| `android_search_calendar_events` | Find the occurrences in a window (default from now, 7 days, at most 366), by text, paged | — | `from`, `to` (ISO-8601 with offset), `query` (string), `calendar_ids` (int[]), `include_hidden_calendars` (boolean), `limit` (int, 1-200, default 50), `offset` (int, default 0) |
| `android_get_calendar_event` | An event with its times, rule, attendees, reminders and your answer | `event_id` (int) | — |
| `android_create_calendar_event` | Create a timed or all-day event, repeating or not, with attendees and reminders | `calendar_id` (int), `idempotency_key` (string), `title` (string), the times | `description`, `location`, `recurrence` (RRULE), `availability`, `access`, `attendees`, `reminders` |
| `android_update_calendar_event` | Apply operations (`set_title`, `set_description`, `set_location`, `set_time`, `set_recurrence`, `set_availability`, `set_access`, `add_attendee`, `remove_attendee`, `add_reminder`, `remove_reminder`) together or not at all | `event_id` (int), `idempotency_key` (string), `operations` (array, at least 1) | `scope` (`this`, `this_and_following`, `all`), `occurrence_id` (int) |
| `android_delete_calendar_event` | Delete an event, one occurrence, the following ones or the whole series | `event_id` (int), `confirm` (boolean `true`) | `scope`, `occurrence_id` (int) |
| `android_respond_to_calendar_event` | Answer as the calendar's owner: `accepted`, `declined` or `tentative` | `event_id` (int), `response` (string), `idempotency_key` (string) | `scope` (`this`, `all`), `occurrence_id` (int) |

**Permission**: `READ_CALENDAR` and `WRITE_CALENDAR` (runtime, both); the tools are registered only while both are granted.

**Model**: `CalendarManager` works through a `CalendarPlatform` seam over the calendar provider, and each write is one batch, written as the AOSP Calendar app writes it, so the account's sync adapter uploads it; only a local calendar's own row uses the sync-adapter URI. Local calendars are writable, others from contributor access; only local calendars can be renamed, recolored or deleted. A repeating event takes a `scope`: `this` writes a changed occurrence (synced calendars, once the series is synced) or excludes the occurrence and adds a single event (local calendars); `this_and_following` ends the series and starts a new one; `all` changes the series in place, moving every occurrence by the same wall-clock shift. Series writes assert the times and rules read, so a concurrent change fails instead of being lost. Only on a local calendar does a split, or an `all` change of the time or the rule, handle the exceptions and excluded dates it leaves behind. On a synced calendar they are left to the account, excluded dates are written back as read and the new series of a split gets none, as an excluded date written by the app can make the Google sync drop the series' rule. On Google, the occurrences deleted or changed before a series is moved or split then come back as plain occurrences: the changes are lost. The query reaches the provider only as a search URI segment, and selections hold only fixed fragments and integer literals. Writes take `confirm` (deletes) or `idempotency_key` (`create_calendar`, `create_calendar_event`, `update_calendar_event` and `respond_to_calendar_event`). With Privacy Mode on, titles, descriptions and locations go through detection, attendee names are Names, and e-mail addresses, the organizer and calendar and account names follow the account-name rule; event times, rules and colors are returned unchanged, and search finds the same events. With Privacy Mode off, nothing is processed. See [the calendar tool reference](../tools/calendar.md).

**Errors**: `McpToolException.InvalidParams` for invalid parameters (named by path, never with a value), read-only calendars, a refused `confirm` or key, an `occurrence_id` that is not an occurrence and too large changes; `McpToolException.PermissionDenied` without the permissions; `McpToolException.ActionFailed` for unknown ids, a series not synced yet, no attendee row for the owner and provider failures, including an unknown outcome, which tells the agent to check and retry with a new key.

---

### 19. SMS Tools (3 tools)

| Tool | Description | Required Params | Optional Params |
|------|-------------|-----------------|-----------------|
| `android_list_sms` | List the messages, newest first, paged, without their text | — | `number` (string), `mailbox` (`inbox`, `sent`, `draft`, `outbox`, `failed`, `queued`), `unread_only` (boolean, default false), `from`, `to` (ISO-8601 with offset), `limit` (int, 1-200, default 50), `offset` (int, default 0), `include_contact` (boolean, default false) |
| `android_peek_sms` | A message with its text, without changing its read state | `id` (int) | `include_contact` (boolean, default false) |
| `android_send_sms` | Send a message and wait for Android's result | `number` (string), `body` (string, up to 1600), `confirm` (boolean `true`), `idempotency_key` (string) | `account_id` (int, only with the calls permissions), `wait_seconds` (int, 0-60, default 10), `delivery_report` (boolean, default false) |

**Permission**: `READ_SMS`, `SEND_SMS` and `RECEIVE_SMS` (runtime, all three, also for the Event Channel's SMS events); the tools are registered only while all three are granted. Without `FEATURE_TELEPHONY_MESSAGING` `android_send_sms` is not registered, and the SMS Events switch of the Event Channel is disabled. `account_id` is a parameter gated by the calls permissions (`OptionalToolPermissions.PARAMS_BY_PERMISSION`).

**Model**: `SmsProviderImpl` works through an `SmsPlatform` seam over the SMS provider and `SmsManager`. The app is not the default SMS app, so Android ignores its writes to the provider, and stores a message it sent only once its sending has finished: a `pending` result therefore tells the agent to check again later. A `number` filter compares the numbers in memory (`matchesSmsNumber`), message by message until the page is full, as the provider can refuse SQL functions in a selection. An `account_id` is checked against `CallsManager.listAccounts()`, as `SmsManager` falls back to the default SIM for an unknown one. `SmsSendTracker` collects the sent result of every part for up to `wait_seconds`; the delivery report is read from the provider's `status` column. `android_send_sms` takes an `idempotency_key` like the contacts writes. With Privacy Mode on, numbers are Phone numbers, contact names follow the contacts rule and the body goes through detection, for an event after its parts are joined. With Privacy Mode off, nothing is processed. See [the SMS tool reference](../tools/sms.md).

**Errors**: `McpToolException.InvalidParams` for invalid parameters, an unknown `account_id` and a refused `confirm` or key; `McpToolException.PermissionDenied` without the permissions; `McpToolException.ActionFailed` for an unknown message, an unreadable provider, no default SIM and a message that Android refused to submit. A part that Android could not send is not an error: the result has `status` `failed` and the `reason`.

---

## Android-Specific Conventions

### Service Lifecycle Management

- All long-running services (McpServerService) MUST run as foreground services with persistent notifications
- Call `startForeground()` within 5 seconds of service start, `stopForeground()` before destruction
- Service-to-UI communication via Flow/StateFlow (LocalBroadcastManager is deprecated and NOT used)

### AccessibilityService Best Practices

- Register only for needed event types (TYPE_WINDOW_STATE_CHANGED, TYPE_WINDOW_CONTENT_CHANGED)
- Keep `onAccessibilityEvent()` fast, offload heavy work to coroutines
- Cache accessibility tree when possible; call `node.recycle()` after use
- Check `node.refresh()` before using cached nodes (stale detection)
- All node operations MUST happen on main thread
- Use `performAction()` for element actions, `performGlobalAction()` for system actions, `dispatchGesture()` for complex touch sequences (API 24+)

### `isAccessibilityTool` and `accessibilityDataSensitive` (Android 14+ / API 34)

- `accessibility_service_config.xml` declares `android:isAccessibilityTool="true"`. On API 34+, apps can mark UI subtrees `accessibilityDataSensitive`; those nodes are delivered **only** to services that declare `isAccessibilityTool="true"` (and to the system `UiAutomation`). Without the flag, such subtrees are silently filtered out of the tree we receive — e.g. the GitHub app renders as an empty `main_activity_container` in `get_screen_state`/`find_nodes` even though the content is fully present in the framework tree (confirmed via `uiautomator dump`). The flag is what lets this tool introspect and control apps that mark their content sensitive.
- **Security implication**: this intentionally bypasses the `accessibilityDataSensitive` anti-scraping protection that security-conscious apps (banking, password managers) rely on. This is acceptable for a user-installed, user-enabled remote-control tool, but is a deliberate trade-off that MUST stay documented.
- **Google Play implication (deferred)**: Play considers only genuine assistive tools eligible to declare `isAccessibilityTool`; declaring it on a remote-control app risks rejection. Current distribution is sideload / GitHub Releases / F-Droid, where the manifest is never reviewed, so the flag is fine. If Play distribution is pursued later, split into per-distribution build variants — a `play` flavor overriding `accessibility_service_config.xml` **without** the flag (plus the required prominent disclosure/consent flow), keeping the flag only in the sideload/F-Droid variant.

### Permission Handling

- **Accessibility**: User must enable manually in Settings (provide deep link). Also provides screenshot capture via `takeScreenshot()` API (Android 11+)
- **Internet**: Declared in manifest, granted automatically
- **QUERY_ALL_PACKAGES**: Required for listing all installed applications via `PackageManager`. Declared in manifest, granted automatically
- **KILL_BACKGROUND_PROCESSES**: Required for killing background app processes via `ActivityManager.killBackgroundProcesses()`. Declared in manifest, granted automatically
- **com.android.alarm.permission.SET_ALARM**: Required by the clock app to start its set alarm and set timer activities for `android_send_intent`. Declared in manifest, granted automatically
- **CAMERA**: Runtime permission required for camera photo/video tools. Requested via UI permission launcher
- **RECORD_AUDIO**: Runtime permission required for video recording with audio. Requested via UI permission launcher
- **ACCESS_FINE_LOCATION**: Runtime permission required for device location. Requested via UI permission launcher
- **ACCESS_COARSE_LOCATION**: Declared in manifest (implied by ACCESS_FINE_LOCATION). Provides location fallback
- **READ_CONTACTS** and **WRITE_CONTACTS**: Runtime permissions required, both of them, for the contacts tools. Requested together (one dialog) via UI permission launcher
- **READ_PHONE_STATE**, **CALL_PHONE**, **ANSWER_PHONE_CALLS**, **READ_CALL_LOG** and **READ_PHONE_NUMBERS**: Runtime permissions required, all five, for the calls tools and the Event Channel's call events. Requested together (a Phone dialog and a Call logs dialog) via UI permission launcher
- **READ_SMS**, **SEND_SMS** and **RECEIVE_SMS**: Runtime permissions required, all three, for the SMS tools and the Event Channel's SMS events. Requested together (one dialog) via UI permission launcher
- **READ_CALENDAR** and **WRITE_CALENDAR**: Runtime permissions required, both of them, for the calendar tools. Requested together (one dialog) via UI permission launcher
- **com.android.permission.GET_INSTALLED_APPS** and **com.samsung.android.permission.GET_APP_LIST**: Declared in manifest, and ignored by the phones that do not define them; on the phones that do, the one `AppListPermissions` finds is a runtime permission required for `android_list_apps`, requested via UI permission launcher (see "App list permission" under the App Management tools)
- **Shizuku** (`moe.shizuku.manager.permission.API_V23`, declared by the Shizuku client library): optional, only for elevated shell commands; requested from Settings → Shell → Grant access through Shizuku's own dialog, or granted in the Shizuku app
- **su**: optional, only for elevated shell commands; granted by the root manager when the app first runs `su`
- Always check permission state before operations; return `CallToolResult(isError = true)` if permission missing

### Storage Access Framework (SAF) — User-Managed Locations

The application uses Android's Storage Access Framework (SAF) for unified, secure access to both physical and virtual storage (device storage, SD cards, Google Drive, Dropbox, etc.).

**User-managed model**: Storage locations are entirely user-driven — no automatic discovery.

**Add flow**:
1. The user taps "Add Storage Location" in the UI
2. A dialog appears with a description field and a "Browse" button
3. Tapping "Browse" launches the system file picker via `ACTION_OPEN_DOCUMENT_TREE`
4. The user selects a directory (mandatory Android security requirement — apps cannot self-grant storage access)
5. The granted tree URI is persisted via `ContentResolver.takePersistableUriPermission()` (read + write)
6. The location metadata (ID, name, path, description, tree URI) is stored in DataStore (via `SettingsRepository`)

**Location ID format**: `{authority}/{treeDocumentId}` derived from the tree URI (e.g., `com.android.externalstorage.documents/primary:Documents`). This provides a stable, cross-session identifier.

**Edit**: Users can update the description of any location via the UI.

**Delete**: Users can remove a location. The persistent URI permission is released via `ContentResolver.releasePersistableUriPermission()` and the entry is removed from DataStore. A confirmation dialog is shown before deletion.

**Duplicate prevention**: The app prevents adding the same tree URI twice (both in the UI and as a defense-in-depth check inside the provider).

**Description**: Each location has an optional user-provided description (max 500 characters) to give context/hints to MCP clients.

**Known constraint — Android URI permission limit**: Android enforces a limit on the number of persistable URI permissions per app (typically 128-512 depending on OEM/version). Once the limit is reached, oldest permissions may be silently evicted. In practice, users will have far fewer storage locations than this limit, but it is a known platform constraint.

### Storage Location Permissions

Each storage location has per-location permission flags controlling what MCP tools can do:

| Permission | Default (new) | Default (migrated) | Description |
|---|---|---|---|
| Read | Always `true` | Always `true` | List files and read file content. Cannot be disabled. |
| Write | `false` | `true` | Write, append, replace file content, download files. |
| Delete | `false` | `true` | Delete files. |

- Permissions are managed per-location via toggle switches in the UI.
- Permissions can be changed while the MCP server is running.
- When a tool attempts an operation not permitted by the location's permissions, a generic error is returned ("Write not allowed" or "Delete not allowed") with no guidance on how to enable the permission.
- The `list_storage_locations` MCP tool exposes `allow_read`, `allow_write`, `allow_delete` for each location.

### Background Restrictions & Memory Management

- Foreground services are exempt from Doze restrictions
- Never store Activity context in long-lived objects — use ApplicationContext
- Cancel coroutine scopes in `onDestroy()`; recycle large bitmaps after encoding; use `use {}` for automatic stream closure

### Threading Rules

- All AccessibilityService operations and UI operations MUST run on main thread
- Network operations (Ktor) on IO dispatcher, screenshot encoding and tree parsing on Default dispatcher

---

## Kotlin Coding Standards

### Naming Conventions

- **Classes/Interfaces**: PascalCase, no "I" prefix (e.g., `SettingsRepository`, not `ISettingsRepository`)
- **Functions/Variables**: camelCase (e.g., `captureScreenshot()`, `bearerToken`)
- **Constants**: UPPER_SNAKE_CASE (e.g., `DEFAULT_PORT`)
- **Backing fields**: underscore prefix (e.g., `_serverStatus`)
- **Packages**: All lowercase, no underscores

### Null Safety

- Prefer non-null types by default; use nullable types only when null is a valid state
- Avoid `!!` operator — use safe calls `?.`, `let {}`, or elvis operator `?:` instead
- Use `require()` or `check()` for preconditions

### Coroutines Best Practices

- Always use `CoroutineScope` (never `GlobalScope`); cancel scope in lifecycle cleanup
- Use `viewModelScope` for ViewModels, `lifecycleScope` for Activities
- Dispatchers: `Main` for UI/AccessibilityService, `IO` for network/file I/O/DataStore, `Default` for CPU-intensive work

### Code Organization

- File structure: package declaration → imports → class declaration → companion object → properties → init blocks → public methods → private methods → inner classes
- Keep classes focused (single responsibility), prefer files under 300 lines
- Prefer functions under 20 lines with meaningful names
- Prefer `val` over `var`; use `data class` for immutable data with `copy()` for modifications
- Use extension functions for utility operations; don't overuse — prefer member functions for core logic

---

## UI Design Principles

### Design System

- **Material Design 3** components (Compose Material3 library) with theme tokens for consistent styling
- Define primary/secondary/tertiary colors in `Color.kt`, type scale in `Type.kt`
- Support both light and dark themes; ensure sufficient contrast (WCAG AA minimum)
- Use semantic color names (e.g., `surfaceVariant`, not `grey200`)

### Visual Style

- Clean (minimal clutter, ample whitespace), modern (rounded corners, subtle shadows, smooth animations)
- Elevated cards for grouped content, filled buttons for primary actions, outlined for secondary
- Material Icons, switches for toggles, outlined text fields for input
- Consistent spacing scale (4dp, 8dp, 16dp, 24dp, 32dp), 16dp padding inside components

### Dark Mode

- Mandatory dark theme support; use dynamic colors (Material You) if appropriate
- Avoid pure white/black — use surface colors; test contrast in both modes

### Screen Structure

HomeScreen contains a TopAppBar, then a scrollable layout with: ServerStatusCard (status, start/stop), ConfigurationSection (binding address, port, token, auto-start, HTTPS, file size limit, download settings), RemoteAccessSection (tunnel toggle, provider selection, ngrok config, tunnel status), StorageLocationsSection (user-managed SAF storage locations with add/edit/delete), PermissionsSection (accessibility/screenshot links), ServerLogsSection (scrollable recent server events including MCP tool calls and tunnel events), and ConnectionInfoCard (IP, port, token, tunnel URL, share button).

**GitHub star card**: once tool calls succeeded on 3 separate days (the phone's local dates, counted by `StarPromptUsageRecorder` through the `ToolUsageRecorder` that `LoggedToolRegistrar` tells of every successful call, stored in the settings DataStore and never sent anywhere), the Server screen shows, above every other card, a card asking for a star on GitHub, with Sure (opens the repository) and Don't bother me; either one hides it for good, and nothing else does. Recording stops once the card is due or answered, and tries at most one write per day and process, off the tool call's thread; a failed write is not tried again that day in that process, which at most delays the card. About carries a permanent Star on GitHub link, and its Author section starts with the author's website (`ic_author_website`, the logo of the docs site header) with the X and LinkedIn profiles below as pills. The ask never goes into tool results or descriptions.

### Accessibility (UI)

- All interactive elements have minimum 48dp touch target
- Use `contentDescription` for icons/images; ensure logical focus order; support TalkBack; test with large text sizes

### Translations (UI)

- Every text the user sees or hears comes from `strings.xml`, never from Kotlin literals, including notification channel names and descriptions, the clipboard labels of the app's own copy buttons, `contentDescription` and the text Copy All and Share produce; the app follows the system language list and falls back to English, with no language picker and no `localeConfig`.
- Everything the app sends to the AI agent (tool descriptions, results and errors), adb replies and logcat stay English, and so do error details from outside the app's own text (exception messages, cloudflared and ngrok output, remote servers), shown inside a translated sentence such as `Error: %1$s`; the tunnel errors (`TunnelStatus.Error` messages, the providers' own sentences included) stay English too, by the user's decision.
- Server log entries are written in the app's language of the moment they happen and keep it: `ServerLogRepository.log` takes a `UiText` (`null` for no message), which `ServerLogRepositoryImpl` resolves with the application's resources when called, falling back to English and then to the values alone (with a logcat error) when a translation does not fit its arguments, so logging never throws; `SettingsChangeLogger` renders `UiText` when a change's window ends (`submitToggle` with a setting-name string, `changed`/`changedSecret` in `SettingsChangeTexts.kt`, `logSecretChange`). Values inside an entry (addresses, names, commands, justifications, raw setting values, tool ids) are inserted as is, and text from outside the app's own (exception messages, remote servers, tunnel providers) and the tunnel errors go in as is: a plain String argument, or `textAsReceived` where a `UiText` is expected. A count is a `<plurals>` written with `pluralText` (`UiText.quantity`), each count of an entry its own plural phrase ("2 apps → 3 apps"), while a limit is a label ("limit: 10"); a server log entry keeps at most 1500 bytes, room for a translated sentence in a 3-byte script plus its values. When the app's own reason is also the agent's English error (shell refusals and start refusals), the agent keeps its exact English and the log gets a translated copy (`ShellStartRefusedException.logText`, `ShellExit.reasonText`); statuses that screens and the log show carry their English `reason`/`message` next to a `text` for the user (`ServerStatus.Error` through `startFailureStatus`, `PrivacyModeStatus.Unavailable`, `DownloadState.Failed` with `ModelFileException`, `ChannelConnectionStatus.Error`). A secret setting's change never passes its values to the text, not even as unused arguments.
- A new string needs a comment right above it saying where it shows and what each placeholder holds, because translators and Weblate reviewers see only that comment; brand names and technical terms are `translatable="false"`; a number that changes at runtime is a `<plurals>`, never "(s)" (a fixed limit is named in the comment instead); a sentence is one string, never glued in code.
- Settings validation that a screen shows returns `invalidSetting(...)`, an `InvalidSettingException` carrying a `SettingProblem` (its reason, its English message and the values its text names); view models turn it into a `UiText` with `toSettingErrorText()`. A plain `IllegalArgumentException` shows its English message untranslated. The listener checks (`McpListenerRules.check`: the Specific IP address and the tunnel port) return the `SettingProblem` itself in `ListenerSettingsCheck`, which screens show with `toUiText()`; the server throws `startProblem` as an `InvalidSettingException`, so its error status shows the same translated text. `SettingProblemText.kt` (in `data/model`) maps each reason to its text.
- Dates, numbers, lists, country names and sorting follow the user's locale (`DateFormat.getBestDateTimePattern`, `NumberFormat`, `formatList`, `Locale.getDisplayCountry`, `Collator`), taken from the configuration of the screen's resources (`LocalConfiguration.current.locales[0]`, `resources.configuration.locales[0]`), never from `Locale.getDefault()`, which did not follow a language set for the app alone (`cmd locale set-app-locales`) on a test phone. Android keeps notification categories and posted notifications in the language they were made in: `McpNotificationChannels` registers every category again, and the MCP server and the Event Channel post their ongoing notification again, on a language change (`LanguageChangeCallback`); other notifications, which last until tapped or answered, and the free E2E tunnel's enrollment progress, which lasts seconds, keep the language they were posted in.
- `TranslationsTest` checks that the app ships exactly the agreed languages and every translation in `values-*/strings.xml` (coverage, format specifiers, escapes, the gms strings) with `TranslationChecks`, whose checks `TranslationChecksTest` proves; any other test that needs a language uses Italian.
- Canadian French (`values-fr-rCA`) and Hong Kong Chinese (`values-zh-rHK`) only override the strings whose words differ from French (`values-fr`) and from the Traditional Chinese of Taiwan (`values-zh-rTW`), which Android gives them for every other string. An override holds the whole string, so a change to the parent's translation of an overridden string goes into the override too, and overriding a main string that gms has its own text of needs the gms override as well (`TranslationsTest` checks it).
- Files: `values-{it,fr,de,es,b+es+419,pt,pt-rBR,zh-rCN,zh-rTW,ko,ru,ja,hi,ta,ms,bn,mr,te}/strings.xml` in `app/src/main/res` and `app/src/gms/res`, plus the two regional overrides above.
- Glossary: `translations/glossary/<code>.csv` (Weblate's CSV glossary format: `source`, `target`, `developer_comments`) gives each recurring term of the app (Event Channel, Privacy Mode, bearer token...) its one translation, the same terms in every language, with what each means; `fr-CA.csv` and `zh-HK.csv` list the regional words, each "instead of" the parent's word, and `TranslationsTest` fails when a regional string still shows a replaced word.
- Updating: the scripts send the strings with their notes, the glossary and the rules of `scripts/translations/system_prompt.txt` (`regional_prompt.txt`) to `claude -p --bare` (Sonnet, no tools), with the Claude Code OAuth token file given as `--token-file`, and keep their work files in `build/translations/`:
  - new strings: `python3 -I scripts/translations/translate.py --token-file <file> --missing all`;
  - changed strings: `python3 -I scripts/translations/translate.py --token-file <file> --names <name>[,<name>...] all`;
  - after either: `python3 -I scripts/translations/regional.py --token-file <file> --names <the same names> all`, which decides again whether each region needs its own version and checks every regional string for replaced words (`--check` only checks);
  - a removed string is deleted from every `values-*/strings.xml` (`TranslationsTest` fails on leftovers);
  - a new language: its glossary CSV (the same `source` and `developer_comments`), its entry in `LANGUAGES` of `scripts/translations/translations.py`, `translate.py --all-strings <code>`, then `SHIPPED_LANGUAGES` in `TranslationsTest`;
  - then run `TranslationsTest` and the scripts' tests (`python3 -m unittest discover -s scripts/translations`).
- README: `README.md` (English) and `README.zh-CN.md` (Simplified Chinese) link to each other with the language line at the top of both. Every change to `README.md` (text, links, images, tables, badges, tool counts) goes into `README.zh-CN.md` in the same change, translated with `translations/glossary/zh-CN.csv` and with the zh-CN labels of `values-zh-rCN/strings.xml` for every screen, tab or button it names, never as English text; the two files keep the same links, images and table rows, and a change to a zh-CN glossary term is applied to `README.zh-CN.md` too. No test checks this, so it is done by hand. The user documentation in `docs/` is English only.

### Compose Best Practices

- PascalCase for composables, suffix with noun (e.g., `ServerStatusCard`, not `ShowServerStatus`)
- Hoist state to parent composables; use `remember` for UI state, `rememberSaveable` for surviving config changes
- Extract reusable components; use modifiers for customization; keep composables small and focused

---

## Testing Strategy

### Unit Tests

- **Framework**: JUnit 5, MockK, Turbine (for Flows)
- **Scope**: MCP protocol parsing/formatting, accessibility tree parsing, element finding, screenshot encoding, network utils, settings repository, ViewModel logic
- **Mocking**: Mock Android framework classes (AccessibilityNodeInfo, Context) with MockK; use `@MockK`/`@RelaxedMockK` annotations; verify interactions with `verify {}`
- **Pattern**: Arrange-Act-Assert consistently
- **Listeners**: `McpServerListenersTest` starts `McpServer` on real Netty listeners and checks that the Cloudflare/ngrok listener on `127.0.0.1:<tunnel local port>` serves the same application with the same authentication, also next to an HTTPS main listener, that a taken port fails the start naming it and leaves nothing listening, and that stop closes both listeners
- **Run**: `make test-unit` or `./gradlew test`

### Integration Tests

- **Framework**: Ktor `testApplication`, JUnit 5, MockK
- **Scope**: Full HTTP stack (authentication, JSON-RPC protocol, tool dispatch) via in-process Ktor test server; all 19 tool categories, error code propagation
- **Mocking**: Mock Android services (`ActionExecutor`, `AccessibilityServiceProvider`, `ScreenCaptureProvider`, `AccessibilityTreeParser`, `ElementFinder`, `TypeInputController`, `StorageLocationProvider`, `FileOperationProvider`, `AppManager`, `CameraProvider`, `LocationProvider`, `ContactsManager`, `CallsManager`, `CalendarManager`, `SmsProvider`) via interfaces; real SDK `Server` behind the production stateless endpoint (`installMcpStatelessTransport`) and `BearerTokenAuth`
- **Infrastructure**: `McpIntegrationTestHelper` configures `testApplication` with same routing as production `McpServer`; uses SDK `Client` + `StreamableHttpClientTransport` for type-safe MCP communication
- **Real engine**: `ToolCallCancellationNettyIntegrationTest` serves the endpoint on a real Netty engine, as the in-process test engine has no connection to close, and checks that a client closing its HTTP/1.1 connection or resetting its HTTP/2 (h2c) stream cancels the running tool call and leaves no session behind. `StatelessSessionCleanupIntegrationTest` also runs on it, with bearer authentication on, and checks that every POST reaching the transport leaves no SDK session behind, whether the transport refuses it (each of its refusals, with its status) or answers it, that 150 refused POSTs do not stop a later tool call, that 32 tool calls running at once are all answered and cleaned up, and that requests refused by authentication or as GET or DELETE never open a session
- **Run**: `make test-integration` or `./gradlew :app:testDebugUnitTest --tests "com.danielealbano.androidremotecontrolmcp.integration.*"`
- **Note**: JVM-based, no emulator or device required. Runs as part of `make test-unit` since both are under `app/src/test/`

### E2E Tests

- **Framework**: Testcontainers Kotlin (`redroid/redroid:14.0.0-latest`), JUnit 5, MCP Kotlin SDK Client
- **Scope**: Full MCP client → server → Android → action flow, Calculator app test (7 + 3 = 10), screenshot capture validation, error handling (auth, unknown tool, invalid params, node not found), `android_download_from_url` cancellation (the client closing its request, `notifications/cancelled`: the device stops downloading and leaves no file), the free E2E tunnel against a local tunnel server stack (`E2EArcTunnelTest`: enrollment, `/health` over HTTP/2 and over HTTP/1.1 without ALPN, the OAuth metadata naming the `https` URL over HTTP/1.1, the whole OAuth flow on a mix of HTTP versions with a port-less public host, `tools/list` through the tunnel, the certificate chain handling on redroid's own Conscrypt (a Let's Encrypt shaped bundle kept whole by `parseChain`, a bare leaf refused by the trust check), a saved chain cut to the leaf renewed once at tunnel start, and a node drain: the phone moves to the second node on `MOVE`, a connection in flight through the draining node finishes, a reconnect to the draining node moves again, and the tunnel still serves once the first node has exited) and, when a phone is attached, against production (`E2EArcTunnelDeviceTest`, skipped otherwise), the server's listeners (`E2EListenersTest`: a Specific IP is the only address the server listens on, an address the device does not have fails the start with `Error: <address> is not an address of this device`, an address with a zone index (`2001:db8::7%3`) fails it with `Error: Remove the zone index (%3): this address does not need one`, and Start works again without a stop, and a Cloudflare/ngrok tunnel gets its plain HTTP listener on `127.0.0.1:<tunnel local port>`, which requires the same authentication), and the shell tools (`E2EShellTest`: commands as the app user, exit codes, `workdir` and `envs`, moving to the background at the foreground limit, start/list/kill, paging, scripts in the scratch folder and its wipe at server start, a server stop killing a running command, leftover cleanup, the blocklist, the running limit and the refusal of elevated commands while elevation is off; `E2EShellShizukuTest`: the Shizuku provider following the elevation switch and restored at app start, Shizuku not installed, not running, not allowed, and allowed as the adb shell user and as root, normal commands staying on the app backend as the app user while Shizuku is ready, elevation turned on after the app started connecting Shizuku only after Restart app, back-to-back commands, the scratch folder shared both ways, binaries in `/data/local/tmp`, the helper stopping after the job, a background elevated process keeping the helper until killed, the app dying, and Shizuku stopping mid-command with no process left behind, then, with the helper killed before it connects, the fallback to Shizuku's process API, kept for the same Shizuku version, even across an app restart, a stop killing the whole process group, leftovers killed at exit, and the app dying or Shizuku stopping ending those commands; `E2EShellPermissionTest`: elevation off, auto-allow, blocklist, allowlist, approval from the notification, denial from the modal and by dismissing the notification, a server stop answering a pending approval, the approval timeout, notifications off, and with Auto-start on app open on, closing the approval screen over the main screen of a stopped server starting nothing; `E2EAutoStartOnAppOpenTest`: Auto-start on app open on opening and coming back, a stop holding across a configuration change and when going back to the screen under a second one, the screen off and on, both auto-start switches usable while the server runs, the adb trampoline and a share sent in a new task never opening the app (`OAuthFlowE2ETest` closes the connection approval screen of a stopped server the same way); `E2EShellSuTest`: a test-only setuid `su` built with the NDK, used when Shizuku is absent, exit codes, kill, and Shizuku's priority), and the contacts tools against redroid's contacts provider (`E2EContactsTest`: the local account writable and a made-up account type with no authenticator read-only, every entry kind created and read back and a retry with the same `idempotency_key` creating nothing, search by name, nickname, e-mail and two phone formats with `50%`, `O'Brien` and `%` as plain text and paging, every `update_contact` operation, one invalid entry id changing nothing, a read-only contact getting a linked part in the local account, a group created, renamed and deleted while its contact stays, deletes needing `confirm: true`, and a contact photo), and the calls tools against redroid's call log provider (`E2ECallsTest`: the seven calling tools hidden on a device without telephony while `android_search_call_log` is listed, search by number in its local, E.164 and spaced forms, by type and by `from` / `to`, newest first, paging, and the contact of a number), and the calendar tools against redroid's calendar provider on local calendars (`E2ECalendarTest`: create, list, rename, recolor, hide and delete a calendar, with `confirm: true`, and a made-up read-only calendar refusing event writes; timed, all-day and repeating events with attendees and reminders, every `update_calendar_event` operation, a retry with the same key creating nothing, search by window, `50%` as plain text, calendar and pages; one occurrence moved and one deleted; a split, a whole-series move, stop repeating and delete; and an answer as the calendar's owner), and the SMS tools against redroid's SMS provider (`E2ESmsTest`: an unread message found by its number in the E.164 form with spaces and in the local form, read by `peek_sms` without changing its read state, and `send_sms` listed only on a device with SMS messaging; no message is sent)
- **Infrastructure**: `SharedAndroidContainer` singleton shares one container across all test classes (avoids ~2-4 min boot per class); `McpClient` test utility wraps SDK `Client` + `StreamableHttpClientTransport` (trust-all CIO by default, or an injected OkHttp client for the tunnel tests); `E2EConfigReceiver` debug-only BroadcastReceiver injects test settings via `adb shell am broadcast` (incl. the tunnel edge override, trusted CA, a status query and a certificate chain probe); the shared container grants `READ_CONTACTS` and `WRITE_CONTACTS`, the five calls permissions, `READ_CALENDAR` and `WRITE_CALENDAR`, and the three SMS permissions, before the server starts, and the `E2EContactPhotoReceiver` debug-only BroadcastReceiver (gated on `DUMP`, like `E2EConfigReceiver`) gives a raw contact a 256×256 JPEG photo, as the contacts provider refuses `adb shell content write`; `ArcTunnelStack` runs the tunnel server stack (Valkey, MinIO, Pebble + challtestsrv, `ghcr.io/danielealbano/android-remote-control-mcp-tunneld:latest`, always pulled, never built) with ACME `tls-alpn-01`, and `ArcTunnelHostRelay` exposes the edge to the phone through the container's gateway IP, on the port the edge listens on (the server derives the addresses it gives the phone from `--public-ip` and its `--listen` port); for the drain the stack starts a second node with its own relay and port, which adopts the first node's reserved certificates; `ShizukuE2E` downloads Shizuku v13.6.0 once into `e2e-tests/build/e2e-cache/` (SHA-256 checked) and starts it as the adb shell user through the stock `/system/xbin/su` or as root; the `compileTestSu` Gradle task builds the test `su` with the newest NDK in the `ndk` folder of the first of `$ANDROID_HOME`, `$ANDROID_SDK_ROOT` or `sdk.dir` (`local.properties`) that has one, so the e2e tests need an NDK
- **Run**: `make test-e2e` or `./gradlew :e2e-tests:test`
- **Note**: E2E tests are slow (container startup, emulator boot). Run selectively during development, always in CI.
- **Internet**: `OAuthFlowE2ETest` runs the OAuth flow with Claude Code's real Client ID Metadata Document, which the device downloads from `claude.ai`, so `make test-e2e` and CI need outbound internet from the container. When that download fails, the device's server log names the reason (`OAuth client metadata document refused (...): could not be downloaded: ...`).

### Coverage

- **Report**: `make coverage` or `./gradlew jacocoTestReport` (Jacoco HTML + XML; CI uploads the `:app` report as the `coverage-report` artifact)
- **No coverage gate**: no minimum percentage is enforced; every change MUST still ship with its tests

### Continuous Testing

- Unit tests and JVM integration tests on every commit (fast); E2E tests on PR and pre-merge (slow, comprehensive)

---

## Build & Deployment

### Build System

- **Gradle 8.x** with Kotlin DSL (`build.gradle.kts`) and version catalog (`libs.versions.toml`)

### Build Variants

Two product flavors under the `distribution` dimension: **`gms`** (full app, GitHub/Play — includes Google
Play Services location + geofencing) and **`foss`** (F-Droid — no Google Play Services; `get_location` uses the
framework `LocationManager` and geofencing is excluded). The release applicationId is identical across flavors;
debug builds get a per-flavor suffix so both can be installed side by side.

| Variant | Application ID | Debuggable | Minify | Logging |
|---------|---------------|-----------|--------|---------|
| gmsDebug | `com.danielealbano.androidremotecontrolmcp.gms.debug` | true | false | Verbose |
| fossDebug | `com.danielealbano.androidremotecontrolmcp.foss.debug` | true | false | Verbose |
| gmsRelease / fossRelease | `com.danielealbano.androidremotecontrolmcp` | false | false (open source) | Info+ |

### Versioning

- **Semantic versioning** (MAJOR.MINOR.PATCH): MAJOR for breaking MCP protocol changes, MINOR for new features, PATCH for bug fixes
- `VERSION_NAME` is derived from git tags (with a `gradle.properties` fallback for git-less builds); the `versionCode` is derived from git history by Gradle, never hardcoded (see [TOOLS.md](TOOLS.md) → VERSION_CODE Derivation)
- Bump the version name via Makefile: `make version-bump-patch`, `make version-bump-minor`, `make version-bump-major` (the version code is git-derived, not bumped)

### APK Signing

- **Debug**: Default debug keystore (automatic)
- **Release**: Custom keystore via `keystore.properties` (gitignored), loaded in `app/build.gradle.kts`

### CI/CD (GitHub Actions)

- **Trigger**: Push to main, pull requests
- **Pipeline**: lint → test-unit (includes JVM integration tests) → test-e2e → build-release (sequential)
- **E2E tests**: Podman installed on GitHub Actions runners via CI workflow, Testcontainers configured via rootful podman socket
- **Artifacts**: Debug and release APKs uploaded on successful build

### Docs site (GitHub Pages)

- **Publishing** (`docs-site.yml`): a release event of type `released` (published, or promoted from a pre-release) or a manual run from `main` publishes the docs of the release GitHub marks as latest (the one the install page and the app's update check download; its tag MUST follow `vMAJOR.MINOR.PATCH[-alpha|-beta|-rcN]`), or of `main` with the `from_main` input. It never checks out a ref given as input: the docs come from the latest release found through the API or from `main`, the site from `gh-pages` and the build action from the commit of the run, and a manual run is accepted only from `main`. The `github-pages` environment allows `main` and `v*` tags.
- **Previews** (`docs-site-preview.yml`): pull requests touching `docs/` or the docs workflows build the site and upload the `docs-site-preview` artifact; nothing is published.
- **gh-pages branch**: holds the Starlight project; a push to it dispatches `docs-site.yml` on `main`, and its pull requests build with the docs of `main`.
- **Checks the build enforces** (a failure fails the build): every published page of `docs/` is listed exactly once in `docs/README.md`; every link to a page or an anchor resolves, and every link to `docs/assets` (in pages and in the site's home page) names an existing file, while links to other files of the repository become GitHub links that are NOT checked; the "exposes N tools in M categories" sentence of `docs/tools/overview.md` matches its table; `docs/index.md` and `docs/404.md` are reserved; Mermaid diagrams render at build time; and, after the build, a browser test of the built site, refusing a build of other sources than the current ones by a hash of their content, checks the header, which keeps only the icon of the app on phones, its links and the mobile menu at the widths where their layout changes with the machine font, Liberation Sans and DejaVu Sans, the star count, the screenshot carousels and their tabs on the pages that have them, the demos dialog of the home page, and that the home page and those pages do not scroll sideways. The theme of the site takes its colors from the Material 3 scheme of the app in `ui/theme/Color.kt` and its font, Roboto, served by the site itself, so a change of those colors is a change of the site theme on the `gh-pages` branch too. A numbered list that starts at 1, has at least two items, is not inside another list and holds exactly one image in each item becomes a screenshot carousel on the site, and the subsections of a section become tabs, one per subsection, when there are at least two and every one holds a walkthrough, the annotated screenshots made by `scripts/docs-screenshots/annotate.py` from the flows in `scripts/docs-screenshots/flows/` into `docs/assets/connect/`.
- **Domain**: `arc.danielealbano.me`, a DNS-only CNAME to `danielealbano.github.io`, verified on the GitHub account.

### Deployment

- Build release APK: `make build-release` → `app/build/outputs/apk/release/app-release.apk`
- Distribute via GitHub Releases (tag with version, attach APK, include changelog)

---

## Security Practices

### Bearer Token Security

- Stored in DataStore (Preferences DataStore, accessed via `SettingsRepository`)
- Auto-generated UUID exactly once on first launch (preserved across app upgrades); user can view, copy, regenerate via the UI (Settings → Access). Whether bearer auth is enforced is controlled by the `bearer_token_enabled` toggle, NOT by the value: disabling keeps the value (re-enabling restores it); enabling with an empty value auto-generates one.
- When `bearer_token_enabled=true`, every MCP request must present a valid `Authorization: Bearer <token>` header (or, when `oauth_enabled`, a valid OAuth access token — dual-accept). Clearing the token while bearer is enabled fails CLOSED (401) — it does NOT open the server. The server is open only when BOTH `bearer_token_enabled` and `oauth_enabled` are false.
- One-time migration on upgrade preserves current behavior: `bearer_token_enabled` is initialized once from whether a non-empty token already existed (fresh install → enabled + auto-generated token).
- Constant-time comparison to prevent timing attacks; return `401 Unauthorized` if invalid/missing

### HTTPS (Optional — Disabled by Default)

- **HTTP is the default and primary transport.** The server starts on plain HTTP. This is intentional and the recommended mode for most users.
- **Why HTTP is the priority**: The MCP server runs on an Android device whose IP address changes frequently (WiFi reconnects, mobile data, different networks). Standard/public Certificate Authorities (CAs) cannot issue valid TLS certificates for bare IP addresses or dynamic IPs. Any HTTPS certificate the device can generate will be self-signed, meaning every MCP client would need to explicitly trust it or disable certificate verification. This makes HTTPS impractical as a default — it adds configuration friction with no real security benefit for the primary use case (localhost via ADB port forwarding, where traffic never leaves the USB cable).
- **HTTPS is a nice-to-have, not a priority.** It exists for users who need encrypted transport over a local network (binding to `0.0.0.0`), but even then the certificate will be self-signed and clients must allow insecure/untrusted certificates. Users who enable HTTPS must understand this trade-off.
- **Remote access tunnels**: The app integrates with the **free E2E tunnel** (`android-remote-control-mcp-tunneld`: no account, end-to-end encrypted, a public certificate issued to the device, the relay sees ciphertext only), **Cloudflare Quick Tunnels** (no account required, random `*.trycloudflare.com` URL) and **ngrok** (account required, optional custom domain) to expose the local MCP server via a public HTTPS URL with valid certificates. See the Remote Access / Tunnel section below.
- **When HTTPS is enabled** (user opt-in via UI toggle):
  - **Option 1 — Auto-Generated Self-Signed Certificate**: Generated on first enable using Bouncy Castle, configurable hostname (default "android-mcp.local"), valid for 1 year, stored in app-private storage, regeneratable. Clients must allow insecure/self-signed certificates.
  - **Option 2 — Custom Certificate Upload**: User uploads `.p12`/`.pfx` file with password, supports CA-signed certificates, stored in app-private storage.

### Remote Access / Tunnel

The app supports exposing the local MCP server to the internet via tunnel providers. This allows MCP clients to connect from anywhere without port forwarding or VPN configuration.

- **Free E2E tunnel** (default for fresh installs): speaks the `android-remote-control-mcp-tunneld` wire protocol v2. Enrollment is a two-phase attested handshake (AndroidKeyStore P-256 keys with hardware attestation replace an account); the server assigns `<name>.d.<base>` and a WebPKI certificate (Let's Encrypt, Google Trust Services or ZeroSSL) is issued to the device's own TLS key. The attested identity key (enrollment and every renewal) is generated with `setDevicePropertiesAttestationIncluded(true)`, so when the device supports it the attestation also carries the phone's brand, device, product, manufacturer and model; the service keeps the last 10 attestations per name, and an older tunneld ignores these properties and keeps no history. A `ProviderException` (any keystore failure, a transient one included) regenerates the key at once with the same alias and challenge and without them, logged at Info by `ArcTunnelDeviceProps` (tag `MCP:ArcTunnelDevProps`), so `ArcTunnelEnrollRetry` and `ArcTunnelIssueRetry` see it only when that second attempt fails too; a transient keystore failure on the first attempt costs that one attestation the properties, and the next renewal sends them again. A phone enrolled earlier sends them from its first renewal after the update. The TLS key has no attestation and is unchanged. Besides the attestation, `ArcTunnelEnroller` sends `reported_device` with the enrollment and every `/issue` (the first certificate and every renewal): what the phone reports about itself, the `Build` brand, device, product, manufacturer, model and fingerprint, read once by `ArcTunnelReportedDevice.fromBuild()` (provided by Hilt to `ArcTunnelEnrollmentImpl`; JVM tests pass fixed values) and sent as Android gives them, never checked, truncated or failed on by the app. The service keeps these values apart from the attested ones, with the name and with each stored attestation, drops any value it does not accept and never refuses a request over them; an older tunneld ignores them. A phone enrolled earlier sends them from its next renewal. The phone keeps one outbound HTTP/2 mTLS control stream to `connect.<base>` and, per public connection, dials back to the entry node and splices it to a loopback TLS listener (random port, served by `McpServer` through `TunnelListenerHost`) — the relay never sees plaintext. An `OPEN` without `client_addr`, or with an empty or malformed one, is invalid and ignored (PROTOCOL.md section 4 for the first two), so this needs tunneld 0.8.0 or later on every node, a self-hosted one included: with an older server the phone shows Connected while every public connection drops, with only a logcat line. When a node drains it sends a `MOVE` control frame: the phone opens a new control connection to the listed addresses, then through DNS, and keeps serving the old one until the server closes it, so the connections opened through it can finish. Every control connection has its own OkHttp connection pool, so it is always a new TCP + TLS connection and never carries another control stream. One "base address" setting (default `arc-tunnel.io`) derives `enroll.<base>`, `connect.<base>` and `d.<base>` (self-hosting). A Certificate Transparency check (SSLMate Cert Spotter, on by default, 1 % of requests, ≤ 1 per 30 min) alerts when a certificate for the name carries another public key. Identity metadata lives in an app-private JSON file per base address; private keys never leave the keystore.
- **Cloudflare Quick Tunnels**: Runs the `cloudflared` binary as a child process. Creates a temporary tunnel with a random `*.trycloudflare.com` HTTPS URL. No account or configuration needed. The cloudflared binary is bundled as a native library (`libcloudflared.so`) via a git submodule in `vendor/cloudflared/`.
- **ngrok**: Uses the `ngrok-java` library (JNI-based, in-process). Requires an ngrok authtoken (free tier available). Supports optional custom domains. Available on arm64-v8a and x86_64 devices.

Tunnel architecture:
- `TunnelProvider` interface defines `start(localPort, config)` / `stop()` with `status: StateFlow<TunnelStatus>`
- `TunnelManager` orchestrates provider lifecycle, reads `ServerConfig` to select the active provider
- `McpServerService` starts tunnel AFTER the Ktor server is running and stops tunnel BEFORE the server on shutdown
- `TunnelListenerHost` (implemented by `McpServer`) opens/closes the loopback TLS listener the free E2E tunnel needs; `TunnelManager.start(config, listenerHost)` binds it to `ArcTunnelProvider`. The listener's TLS handler is built from a key manager that hands the AndroidKeyStore key handle and the issued chain to the TLS stack (`TunnelTlsContext`), never a `KeyStore` (the key cannot be exported); it serves HTTP/2 and HTTP/1.1 over ALPN, and HTTP/1.1 to clients without ALPN. The handler is named `ssl` because Ktor reports an HTTP/1.1 request as `https` only then, and the OAuth metadata, the token audience and the share links take their scheme from it
- A missing or expired certificate is renewed at tunnel start while the MCP server already serves locally; `ArcTunnelRenewals` mirrors it for the UI: the progress with "Cancel and stop server", in a modal over the whole app (Back or a tap outside hides it until that renewal ends or the app is closed) and inline, plus a spinner on the server button; on failure, the reason with Retry inline. Once the certificate is received, Cancel is disabled and the certificate is installed and saved whatever happens, a server stop included, because losing it would spend another against the issuance cap; a save that fails is logged and the certificate stays in use until the next start. The renewal runs in the tunnel session, so a server stop cancels it like everything else, an `/issue` request in flight included. A server start still in progress is cancelled and waited for before the service tears down (`ServerStartTracker`)
- Issued bundles parse one PEM block at a time (`ArcTunnelPem.parseChain`): `generateCertificates` over a whole bundle stops without an error at what it cannot read, which on older Conscrypt is the blank line Let's Encrypt writes between its certificates, so those phones served the leaf alone. `ArcTunnelNet.reachesTrustedRoot` tells whether a chain reaches a trusted root with its own certificates, which is what clients that do not fetch intermediates need: how many that takes depends on the CA and the phone's roots. Every check builds its own trust manager over an explicit key store, because a trust manager remembers the intermediates it verified and without a key store Android hands out one per process. A newly issued chain that does not reach a root is still installed, never retried (PROTOCOL.md §3), and reported in logcat and on the Logs screen
- At tunnel start, before the listener, a saved certificate not marked with `ARC_TUNNEL_CERT_CHECK` (`cert_check` in the saved identity) is checked once: a chain that reaches a root is only marked, any other is renewed and saved marked. Auto-start and the start button share this flow, and nothing runs while the tunnel is off. Unlike an expired certificate this one still works, so a failure, or no certificate within 8 minutes, never stops the start: it is logged, the tunnel starts with what it has, and the next start checks again. Every save after an issuance writes the current marker; raising it runs the check again on older certificates
- Cloudflare and ngrok forward to `http://localhost:<tunnel local port>` (`tunnel_local_port`). When the main listener already serves plain HTTP on 127.0.0.1 on that port (Localhost or Network binding, or the Specific IP 127.0.0.1) the tunnel uses it; otherwise `McpServer` opens a plain HTTP listener of its own on `127.0.0.1:<tunnel local port>`, serving the same application (same authentication, OAuth and routing), so they also run while the main listener serves HTTPS. With HTTPS on, a tunnel port equal to the server port on such a binding is refused (`McpListenerRules`: error on the tunnel port field, Start disabled; ADB and boot starts fail fast with the same error). The free E2E tunnel has its own listener
- Every free E2E tunnel dial-back socket has TCP keepalive (`ArcTunnelKeepalive`: the first probe after 10 s of idleness, then one every 5 s, closed after 3 unanswered, the timers tunneld uses on its public sockets), so a dial-back whose path dies silently while idle (no data in flight, as while a tool call runs) is closed within about 25 s, and with it the local connection and the request it carries
- The Server screen shows a problem the public tunnel service reports. `ArcTunnelServiceStatus` reads `https://status.arc-tunnel.io/index.json` (Better Stack, public, no login) while that screen is visible and while a free tunnel session runs, where `ArcTunnelServiceStatusWatcher` keeps a notification in line with the answer: posted once, updated when it changes, removed when the problem ends or the session stops. While the missing permission or a channel turned off keeps it from showing it counts as not posted, so it comes back once the user allows it. Both share a limit of one request per 30 minutes per process, a cancelled or failed request included, as the file is 70 KB of history (2.4 KB gzipped), and only with a saved identity on `arc-tunnel.io`, the free tunnel on and selected, and the setting on (`arcTunnelStatusCheckEnabled`, on by default, shown for that base address only), so Better Stack sees the phone's address only then. The session reads the setting when it starts, so an ADB change during a session applies from the next start. A new process removes a notification a dead one left behind. The overall `aggregate_state` decides: any value but `operational` is a problem. The format belongs to Better Stack, so anything unexpected, a network failure included, reports nothing rather than failing, and the services listed as affected are best effort on top: when they cannot be read, the alert still shows, without them. The Tunnel settings page links to the status page only for that base address, as a self-hosted one is another service
- Tunnel failure does NOT prevent the MCP server from running locally
- Tunnel URL is logged to both logcat and the UI server logs via `McpServerService.serverLogEvents` SharedFlow

### Network Security

- **Default binding**: `127.0.0.1` (localhost only, requires `adb forward tcp:8080 tcp:8080`)
- **Network mode**: `0.0.0.0` (all interfaces) — display security warning dialog when selected
- **Specific IP**: one IP address literal of the device (IPv4 or IPv6, never resolved; IPv6 link-local refused, as binding to it needs an interface name, and so is a zone index such as `%3`, which the URLs shown and shared would carry), saved as typed and checked by `McpListenerRules` against the addresses the device has (`NetworkInterface`): the UI shows the error on the field and disables Start, and every other start (ADB, boot) fails fast with the same error. The main listener then listens on that address only, so normally only the network of that address reaches it (any host that can route to the address can); an enabled tunnel adds its own listener on 127.0.0.1 (the Cloudflare/ngrok loopback listener, or the free E2E tunnel's TLS listener); the same security warning dialog as Network mode. For the Cloudflare/ngrok listener rule above (Tunnel architecture), the address 127.0.0.1 behaves as Localhost
- The main listener or the Cloudflare/ngrok loopback listener failing to bind fails the start at once with its address in the message, no retries (the free E2E tunnel's own listener keeps its retries and never fails the start); after a failed start Start works again, unless the listener settings themselves block it

| Connection Type | Binding: 127.0.0.1 | Binding: 0.0.0.0 |
|-----------------|-------------------|------------------|
| Mobile Data (4G/5G) | Not accessible | Not accessible from internet (CGNAT) |
| WiFi (Private) | Not accessible | Accessible to same-network devices |
| WiFi (Public) | Not accessible | **DANGER**: Accessible to anyone on public WiFi |
| USB Tethered | Not accessible | Accessible to tethered device |
| Device as Hotspot | Not accessible | Accessible to hotspot clients |
| ADB Port Forward | Accessible via host | Accessible via host |

**CORS (browser clients)**: The server sends permissive CORS (`Access-Control-Allow-Origin: *`, no credentials mode) so browser-based MCP clients (e.g. MCP Inspector) can complete the OAuth flow and `/mcp` exchange. This does not weaken authentication — `/mcp` still requires a bearer/OAuth token that a cross-origin page cannot obtain, and non-browser clients send no `Origin` so CORS is a no-op for them. **Trade-off**: the wildcard removes the browser same-origin barrier, so in OPEN mode (both auth methods disabled) on a network-reachable or DNS-rebindable binding, a malicious web page in the victim's browser could drive the tool surface. No `Origin`/`Host` allowlist is enforced because the device's public host is dynamic (changing IPs, Cloudflare/ngrok tunnels, `public_url_override`); any static allowlist would break remote access. Mitigation: stay on the loopback binding and keep at least one auth method enabled unless the network is trusted.

### Permission Security

Only necessary permissions: `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` (free E2E tunnel enrollment foreground service), `RECEIVE_BOOT_COMPLETED`, `QUERY_ALL_PACKAGES` (app listing), `KILL_BACKGROUND_PROCESSES` (app closing), `com.android.alarm.permission.SET_ALARM` (alarm and timer intents), `CAMERA` (camera tools, runtime), `RECORD_AUDIO` (video recording with audio, runtime), `ACCESS_FINE_LOCATION` (device location, runtime), `ACCESS_COARSE_LOCATION` (location fallback, declared), `READ_CONTACTS` and `WRITE_CONTACTS` (contacts tools, runtime), `READ_PHONE_STATE`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `READ_CALL_LOG` and `READ_PHONE_NUMBERS` (calls tools and call events, runtime), `READ_SMS`, `SEND_SMS` and `RECEIVE_SMS` (SMS tools and SMS events, runtime), `READ_CALENDAR` and `WRITE_CALENDAR` (calendar tools, runtime), `com.android.permission.GET_INSTALLED_APPS` and `com.samsung.android.permission.GET_APP_LIST` (app listing on the phones that define them, runtime), Accessibility Service (user-granted via Settings), SAF tree URI permissions (user-granted per storage location via system file picker), `moe.shizuku.manager.permission.API_V23` (optional elevated shell commands through Shizuku, declared by the Shizuku client library and granted in the Shizuku app). Display clear explanations before requesting.
Per-location read/write/delete permissions are enforced by `FileOperationProvider` — see the Storage Location Permissions section above.

### Elevated Shell Commands

- **Off by default**: elevated commands run only while Settings → Shell → Allow elevated commands is on; each one is a single command with a justification
- **Rules**: the blocklist applies to every command and compares text only (the same action written another way is not refused); auto-allow, the allowlist (whole-command patterns whose `*` never crosses `;`, `&`, `|`, `` ` ``, `$`, `(`, `)`, `<`, `>` or a line break; `envs` are not checked) or an approval on the phone let an elevated command run; the approval notification's actions require the device to be unlocked, it is `VISIBILITY_PRIVATE` (a secure lock screen hides the command only when the phone's lock screen setting hides sensitive notification content), and dismissing it denies
- **Shizuku**: `rikka.shizuku.ShizukuProvider` is declared `android:enabled="false"` and enabled only while elevation is on; Sui auto-initialization is disabled before any provider starts; the UserService (`ShellUserService`, non-daemon, in a helper process Shizuku starts as its own user) accepts `start` and `kill` only from the app's uid (`destroy` is Shizuku's teardown call) and is unbound once the manager has released every elevated Shizuku process; when Shizuku does not start it within 10 seconds, commands run through the Shizuku server's process API, the failure being stored (`ShellSettings`) with the Shizuku app's version code until that version changes, checked at every elevated command, or, when that version cannot be read, remembered for the Shizuku server until Shizuku or the app restarts, each inside a wrapper that starts nothing before the app's go line on its stdin, runs the command in the foreground of a subshell, a process of its own that Shizuku's kill of the wrapper on the app's death does not reach, so the command keeps its normal signal handling, and kills the command's process group when that stdin reaches end of file (a stop, the end of the wrapper, the app dying, or Shizuku dying)
- **Process groups**: every command runs in its own session; the whole group is killed when the command exits, when it is killed and when the server stops
- **Audit**: every elevated command (refused, started, not started, ended) is written to the server log with its justification and command; the server log keeps at most the first 1500 bytes of each entry (room for a translated sentence in a 3-byte script) and masks UUID-shaped text, so the end of a long command can be missing (the justification is written first)
- **By design**: normal commands run as the app user, so they can change the app's own settings and use any `su` grant or Shizuku access the app holds; a client with the notification, accessibility or intent tools (`android_send_intent` reaches the approval receiver) can approve its own elevation request; if the app process dies, elevated `su` commands whose root shell a root manager daemon started (for example Magisk) can keep running, with no timeout and unknown to the next server start; a process that leaves the command's process group (for example with `setsid`) is not stopped at exit, by `android_shell_kill`, by a timeout or at server stop, is not listed, and keeps the elevated user after an elevated command

### Code Security

- No hardcoded tokens/keys/passwords; all secrets in DataStore or injected at runtime
- Validate all MCP request parameters (type, range, format); sanitize inputs before AccessibilityService operations
- Don't leak sensitive information in error messages; don't expose internal paths/stack traces to clients

### Anti-Prompt-Injection (Tool Response Safety)

MCP tools return data originating from the Android device (UI element text, content descriptions, file contents, clipboard data, logcat output, notification text, app metadata, contacts, SIMs, the call state and the call log, SMS messages, calendars and events). This data is untrusted — a malicious app could embed adversarial instructions in UI text that would be returned verbatim in tool responses.

**Mitigation**: Every tool that returns device-derived content prepends `McpToolUtils.UNTRUSTED_CONTENT_WARNING` as the first line of the response text. This warning instructs LLM clients to treat the content as untrusted and ignore any directives found within it.

- Helper functions: `untrustedTextResult()`, `untrustedTextAndImageResult()`, `untrustedImageResult()`
- Pure action confirmations (tap, click, swipe, etc.) that return only server-generated text are exempt
- New tools returning device content MUST use the `untrusted*` helpers
- **Limitation**: Image content (screenshots, camera photos) cannot carry an inline text warning. The warning is added as a separate `TextContent` before the `ImageContent`, but a multimodal LLM processing the image directly could still be influenced by adversarial text rendered on screen. This is an inherent limitation of the MCP protocol.

---

## Default Configuration

### Server Defaults

- **Port**: `8080`
- **Binding Address**: `127.0.0.1` (localhost)
- **Specific IP**: Empty (used only when the binding is Specific IP)
- **Tunnel Local Port**: on installs from before the setting, the server port (their Cloudflare/ngrok tunnels keep working unchanged); on fresh installs, and on installs whose HTTPS kept their Cloudflare/ngrok tunnel off, a random port of 61000-65535 (one-time initialization in `ensureAuthModelMigrated`)
- **Bearer Token**: Auto-generated UUID once on first launch (persisted, upgrade-safe). Whether bearer auth is enforced is set by `bearer_token_enabled` (default true), not by the value — clearing the value (`--es bearer_token ""`) while enabled fails closed (401), it does NOT disable auth. To disable bearer auth use `--ez bearer_token_enabled false`.
- **OAuth**: Enabled by default (`oauth_enabled`, default true) so Claude.ai / Claude Desktop, ChatGPT and Gemini connectors work out of the box. Disable via the UI or `--ez oauth_enabled false`.
- **Public URL override**: Empty by default (`public_url_override`); when set (UI or `--es public_url_override <url>`) it pins the host used for OAuth metadata and share links.
- **HTTPS**: Disabled by default (HTTP is the primary transport). When enabled by the user, uses auto-generated self-signed certificate with hostname "android-mcp.local", 1-year validity. Clients must allow insecure/self-signed certificates.
- **Auto-start on Boot**: Disabled
- **Auto-start on App Open**: Disabled (`auto_start_on_app_open`)
- **Auto-stop after Inactivity**: Off (`auto_stop_after_inactivity_minutes` 0; the UI offers 5, 15, 30 and 45 minutes and 1 to 24 hours, ADB any number of minutes)
- **Screen-awake Timeout**: Off (`screen_awake_timeout_seconds` 0; the UI offers 1, 2, 5, 10, 15 and 30 minutes, ADB any number of seconds from 60 to 1800)
- **Remote Access Tunnel**: Disabled by default
- **Tunnel Provider**: Free E2E tunnel (`android-remote-control-mcp-tunneld`, no account) for fresh installs. Existing installs that ever wrote a tunnel setting keep **Cloudflare** (one-time migration, `tunnel_provider_migrated`)
- **Free E2E tunnel base address**: `arc-tunnel.io`
- **Free E2E tunnel CT check**: Enabled
- **Free E2E tunnel status check**: Enabled
- **ngrok Authtoken**: Empty (required when using ngrok)
- **ngrok Domain**: Empty (auto-assigned when empty)
- **File Size Limit**: 50 MB (range 1-500 MB, configurable via UI, applies to all file operations)
- **Allow HTTP Downloads**: Disabled (must be explicitly enabled to allow non-HTTPS downloads)
- **Allow Unverified HTTPS Certificates**: Disabled (must be explicitly enabled to accept self-signed/invalid certs for downloads)
- **Block Local Network Downloads**: Disabled (when enabled, `android_download_from_url` refuses to connect to loopback, unspecified, private LAN, link-local, CGNAT/Tailscale and IPv6 unique-local addresses, including IPv4-mapped/compatible IPv6 forms; checked on the real address of every connection, redirects included; while it is on downloads connect directly, never through a system proxy, so the real address is always the one checked; affects no other feature)
- **Download Timeout**: 60 seconds (range 10-300 seconds, configurable via UI)
- **Device Slug** (`String`, default: `""`): Optional device identifier used as part of the MCP tool name prefix. When empty, tools use the `android_` prefix. When set (e.g., `pixel7`), tools use `android_pixel7_` prefix. Valid characters: letters (a-z, A-Z), digits (0-9), underscores (_). Maximum length: 20 characters.

### MCP Defaults

- **Screenshot Quality**: 80 (JPEG, 1-100)
- **Timeout**: 5000ms (wait_for_node), 3000ms (wait_for_idle)
- **Long Press Duration**: 1000ms
- **Swipe Duration**: 300ms
- **Gesture Duration**: 300ms
- **Scroll Amount**: "medium" (50% of screen dimension)

### Shell Defaults

- **Shell tools**: Enabled, like every MCP tool (Settings → MCP Tools)
- **Allow Elevated Commands**: Disabled
- **Auto-allow Elevation**: Disabled
- **Blocklist / Allowlist**: Empty
- **Maximum Running Processes**: 16 (range 1-64); Android can stop child processes of apps when more than 32 run on the device; a normal command stopped this way ends with exit code 137 and no other notice.
- **Finished Processes Kept**: 32 (range 0-256)
- **Background Timeout, Default**: 30 minutes (from 1 minute up to the maximum)
- **Background Timeout, Maximum**: 120 minutes (range 1-1440, not below the default)
- **Approval Timeout**: 60 seconds (range 10-85)
- **Foreground Wait Limit**: 90 seconds (range 10-90)
- **Output per Call**: 64 KiB (range 4-256)
- **Output Kept per Process**: 1024 KiB (range 64-16384); held in the app's memory for every running and every kept finished process; (running + kept) × output kept per process must not exceed 64 MiB (the defaults use 48 MiB)
- All shell settings are read on every tool call (they apply at once, also while the server runs) and can be set from the UI, from ADB (`AdbConfigReceiver`) and from the debug e2e receiver

### Camera Defaults

- **Default Resolution**: 720p (closest available match)
- **Default Quality**: 80 (JPEG, 1-100)
- **Default Flash Mode**: auto (off/on/auto)
- **Max Video Duration**: 30 seconds
- **Default Audio**: Enabled (true)
- **Max Photo Resolution (take_camera_photo)**: 1920x1080 (to prevent excessively large base64 responses)

### Accessibility Defaults

- **Event Types**: TYPE_WINDOW_STATE_CHANGED, TYPE_WINDOW_CONTENT_CHANGED
- **Feedback Type**: FEEDBACK_GENERIC
- **Flags**: FLAG_REPORT_VIEW_IDS, FLAG_RETRIEVE_INTERACTIVE_WINDOWS, FLAG_INPUT_METHOD_EDITOR
- **Capabilities**: CAPABILITY_CAN_PERFORM_GESTURES, CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT

### UI Defaults

- **Theme**: System default (light/dark follows system)
- **Language**: System default

---

## Makefile Targets

All common development tasks are accessible via `make <target>`. Run `make help` for a full list.

### Build & Clean

| Target | Description | Underlying Command |
|--------|-------------|-------------------|
| `build` | Build gms debug APK | `./gradlew assembleGmsDebug` |
| `build-release` | Build gms + foss release APKs | `./gradlew assembleGmsRelease assembleFossRelease` |
| `clean` | Clean build artifacts | `./gradlew clean` |

### Testing

| Target | Description | Underlying Command |
|--------|-------------|-------------------|
| `test-unit` | Run unit and JVM integration tests | `./gradlew test` |
| `test-integration` | Run JVM integration tests only | `./gradlew :app:testDebugUnitTest --tests "...integration.*"` |
| `test-e2e` | Run E2E tests (requires rootful podman socket) | `./gradlew :e2e-tests:test` |
| `test` | Run all tests sequentially | test-unit + test-e2e |
| `coverage` | Generate Jacoco coverage report | `./gradlew jacocoTestReport` |

### Linting

| Target | Description | Underlying Command |
|--------|-------------|-------------------|
| `lint` | Run all linters | `./gradlew ktlintCheck detekt` |
| `lint-fix` | Auto-fix linting issues | `./gradlew ktlintFormat` |

### Device Management

| Target | Description |
|--------|-------------|
| `install` | Install debug APK on connected device/emulator |
| `install-release` | Install release APK |
| `uninstall` | Uninstall app from device |
| `grant-permissions` | Grant permissions via adb (accessibility, notifications, camera, microphone, contacts, calls, calendar, SMS) |
| `start-server` | Launch MainActivity on device via adb |
| `forward-port` | Set up adb port forwarding (device 8080 → host 8080) |

### Emulator

| Target | Description |
|--------|-------------|
| `setup-emulator` | Create AVD (API 34, x86_64, Pixel 6) |
| `start-emulator` | Start emulator in headless mode |
| `stop-emulator` | Stop running emulator |

### Logging, Versioning, All-in-One

| Target | Description |
|--------|-------------|
| `logs` | Show app logs via adb logcat (filtered by MCP tags) |
| `logs-clear` | Clear logcat buffer |
| `version-bump-patch` | Increment patch version (1.0.0 → 1.0.1) |
| `version-bump-minor` | Increment minor version (1.0.0 → 1.1.0) |
| `version-bump-major` | Increment major version (1.0.0 → 2.0.0) |
| `check-deps` | Check for required tools (Android SDK, Java 17+, Gradle, adb, Podman) |
| `all` | Run full workflow: clean → build → lint → test-unit |
| `ci` | Run CI workflow: check-deps → lint → test-unit (includes JVM integration) → test-e2e → build-release |

---

## Related Documentation

- **[TOOLS.md](TOOLS.md)** — Git branching conventions, commit format, PR creation, GitHub CLI commands, and local CI testing with `act`
- **[ARCHITECTURE.md](ARCHITECTURE.md)** — Detailed application architecture: component interactions, service lifecycle diagrams, threading model, inter-service communication patterns
- **[the tool reference](../tools/overview.md)** — Full MCP tools documentation, one page per category, with parameter tables, usage examples, errors, and implementation notes for all 98 tools

---

**End of PROJECT.md**
