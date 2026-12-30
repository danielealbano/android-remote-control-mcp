# Application Architecture

This document describes the runtime architecture of the Android Remote Control MCP application.
It focuses on **how** components interact at runtime rather than **what** they are
(for design decisions and specifications, see [PROJECT.md](PROJECT.md)).

---

## Component Diagram

```mermaid
graph TB
    Client["MCP Client (AI)"]
    Client -->|"HTTP or HTTPS/TLS 1.2+"| McpServerSvc

    subgraph Device["Android Device"]
        subgraph MainAct["MainActivity (Compose UI)"]
            VM["MainViewModel"]
            VM --- Settings["Settings"]
            VM --- Status["Status"]
        end

        subgraph AccSvc["McpAccessibilityService (System-managed)"]
            TreeParser["AccessibilityTreeParser"]
            ElemFinder["ElementFinder"]
            ActionExec["ActionExecutor"]
            ScreenEnc["ScreenshotEncoder"]
            TypeInputCtrl["TypeInputController"]
        end

        subgraph StorageSvc["Storage & App Services"]
            StorageProv["StorageLocationProvider"]
            FileOps["FileOperationProvider"]
            AppMgr["AppManager"]
            IntentDisp["IntentDispatcher"]
            LocationProv["LocationProvider"]
            ContactsMgr["ContactsManager\n(contacts provider)"]
            CallsMgr["CallsManager\n(Telecom, Telephony, call log)"]
            SmsProvider["SmsProvider\n(SMS provider, SmsManager)"]
            CalendarMgr["CalendarManager\n(calendar provider)"]
        end

        subgraph NotifSvc["McpNotificationListenerService (System-managed)"]
            NotifProv["NotificationProvider"]
        end

        subgraph CameraSvc["Camera Services"]
            CamProv["CameraProvider\n(CameraX)"]
            SvcLifecycle["ServiceLifecycleOwner"]
            CamProv --> SvcLifecycle
        end

        subgraph McpServerSvc["McpServerService (Foreground Service)"]
            subgraph Ktor["McpServer (Ktor)"]
                HTTP["Main listener :8080 (HTTPS optional)\n127.0.0.1, 0.0.0.0 or a specific IP"]
                StreamHTTP["Streamable HTTP /mcp\n(stateless, POST only; JSON-only, no SSE)"]
                Auth["BearerTokenAuth (global)"]
                SDK["SDK Server → Server.addTool()"]
                HTTP --> StreamHTTP --> Auth --> SDK
                TLSL["Loopback TLS listener\n(TunnelListenerHost, free E2E tunnel)"]
                TLSL --> StreamHTTP
                LocalL["Plain HTTP listener\n127.0.0.1:tunnel local port\n(Cloudflare/ngrok, when needed)"]
                LocalL --> StreamHTTP
            end
            subgraph Tunnel["TunnelManager (optional)"]
                Arc["ArcTunnelProvider\n(free E2E tunnel, in-process)"]
                CF["CloudflareTunnelProvider\n(process-based)"]
                Ngrok["NgrokTunnelProvider\n(in-process JNI)"]
                PubURL["Public HTTPS URL\n(*.d.arc-tunnel.io / *.trycloudflare.com / ngrok)"]
                Arc --> PubURL
                CF --> PubURL
                Ngrok --> PubURL
            end
            Arc -. "dial-back splice" .-> TLSL
            CF -. "localhost:tunnel local port" .-> LocalL
            Ngrok -. "localhost:tunnel local port" .-> LocalL
            CF -. "or, same port, plain HTTP on 127.0.0.1" .-> HTTP
            Ngrok -. "or, same port, plain HTTP on 127.0.0.1" .-> HTTP
            subgraph Shell["Shell tools"]
                ShellAuth["ShellCommandAuthorizer\n(blocklist, elevation rules)"]
                Approvals["ElevationApprovalCoordinator\n(notification + modal)"]
                ShellMgr["ShellProcessManager"]
                ShellAuth --> Approvals
            end
        end

        AppSh["/system/bin/sh\n(app user, normal commands)"]
        subgraph ShizukuSrv["Shizuku server (adb shell user or root, optional)"]
            ShellUserSvc["ShellUserService\n(shell helper process)"]
            ShizukuProc["Process API\n(a wrapper per command, when the helper does not start)"]
        end
        SuBin["su\n(root manager, optional)"]

        MainAct -->|"StateFlow (status)"| McpServerSvc
        SDK -->|"Singleton\n(companion object)"| AccSvc
        SDK --> StorageSvc
        SDK --> LocationProv
        SDK --> CameraSvc
        SDK --> NotifSvc
        SDK --> ShellAuth
        SDK --> ShellMgr
        ShellMgr --> AppSh
        ShellMgr -->|"elevated: AIDL + pipe"| ShellUserSvc
        ShellMgr -->|"elevated: newProcess + pipes"| ShizukuProc
        ShellMgr -->|"elevated: su -c"| SuBin
    end
```

---

## Service Lifecycle

### Startup Sequence

1. **User opens app** -> `MainActivity.onCreate()` renders Compose UI
2. **User enables accessibility** -> System starts `McpAccessibilityService`
   - `onServiceConnected()` stores `instance` in companion object
   - Service remains running until disabled in Settings
3. **User taps "Start Server"** -> `MainViewModel.startServer()` called (a "Register with" button's Start or Restart goes through `McpServerStarter` instead, which stops a running server first)
   - Sends `ACTION_START` intent to `McpServerService`
   - `McpServerService.onStartCommand()`:
     a. Calls `startForeground()` with notification (within 5 seconds)
     b. Reads `ServerConfig` from `SettingsRepository`, and refuses the start with `ServerStatus.Error` when `McpListenerRules` refuses its listener settings (Specific IP, tunnel local port), then empties the shell scratch folder and lets the shell process manager and the elevation approvals accept requests (`ShellLifecycle.onServerStart()`), and lets the keyed contacts and calendar writes, `place_call` and `send_sms` in again (`IdempotencyStore.onServerStart()`)
     c. Gets/creates SSL keystore from `CertificateManager` (only if HTTPS enabled)
     d. Creates `McpServer` with config, keystore, SDK `Server` (MCP Kotlin SDK) and the port of the Cloudflare/ngrok loopback listener when one is needed (`McpListenerRules.tunnelListenerPort`)
     e. Starts `InactivityTimer` when auto-stop is set, then Ktor: the main listener on the chosen address and port (HTTP by default, HTTPS if enabled) and the Cloudflare/ngrok loopback listener (plain HTTP on `127.0.0.1:<tunnel local port>`), each bind probed first so a taken port fails the start at once
     f. Updates `ServerStatus.Running` via companion-level StateFlow
     g. If tunnel enabled: starts `TunnelManager` with the same `ServerConfig` and the `McpServer` as `TunnelListenerHost` (free E2E tunnel: resumes the saved identity, renews a missing or expired certificate, or a saved chain the once-only check finds incomplete (both shown in the UI through `ArcTunnelRenewals`), opens the loopback TLS listener and the control stream; Cloudflare/ngrok: forward to `http://localhost:<tunnel local port>`)
     h. Tunnel status and URL logged to UI via `serverLogEvents` SharedFlow

### Shutdown Sequence

1. **User taps "Stop Server"** -> `MainViewModel.stopServer()` called
   - Sends `ACTION_STOP` intent to `McpServerService`
   - `McpServerService.onDestroy()` (a server start still in progress is cancelled and waited for first, at most 5 s, through `ServerStartTracker`):
     a. Updates `ServerStatus.Stopping` via companion-level StateFlow, then cancels pending elevation approvals, whose tool calls end at once with the refusal that the server is stopping (the answer is lost if the server closes the connection first) (`ShellLifecycle.onServerStopping()`), and ends the keyed contacts and calendar writes and the `place_call` and `send_sms` calls that have not started their change: their calls answer that nothing was written, while a started change completes; new keys are refused until the next start, while a retry of a key already used still gets its result (`IdempotencyStore.onServerStopping()`)
     b. Stops tunnel (with 3s ANR-safe timeout) — tunnel stops BEFORE server
     c. Stops Ktor server gracefully (1s grace + 5s timeout), then kills every shell process and ends it, logging the elevated ones (`ShellLifecycle.onServerStop()`); shell commands and elevation approvals are refused until the next start
     d. Stops `InactivityTimer`, last because the end of the last tool call or command sets its alarm
     e. Cancels coroutine scope
     f. Clears singleton instance
     g. Updates `ServerStatus.Stopped` via companion-level StateFlow

2. **Nobody uses the server for the set time** (Auto-stop after inactivity) -> `InactivityTimer` calls back `McpServerService`
   - Posted to the main thread, which logs the reason and posts the `InactivityStopNotifier` notification
   - Then the same as `ACTION_STOP`: persists `server_running` false, so an app update does not restart the server, and `stopSelf()` leads to `onDestroy()` above; tool calls arriving meanwhile are refused

### McpNotificationListenerService Lifecycle

- **Type**: Android `NotificationListenerService` (system-managed)
- **Lifecycle**: Runs as long as enabled in Settings > Notification access
- **Singleton**: Stores `instance` in `@Volatile` companion property
- **Connected**: `onListenerConnected()` sets singleton instance
- **Disconnected**: `onListenerDisconnected()` clears singleton instance
- **Destroyed**: `onDestroy()` clears singleton instance
- **Memory**: `onLowMemory()` and `onTrimMemory()` logged for diagnostics

### Auto-Start on Boot

1. Device boots -> Android delivers `BOOT_COMPLETED` broadcast
2. `BootCompletedReceiver.onReceive()`:
   a. Reads auto-start setting from `SettingsRepository`
   b. If enabled: starts `McpServerService` via `startForegroundService()`
   c. If disabled: does nothing

### Auto-Start on App Open

1. `MainActivity.onStart()` -> `AutoStartOnAppOpenViewModel.onScreenStarted()` -> `AppScreens.onStarted()` (app-wide count of the started `MainActivity` instances and approval screens, which call `AppScreens.track`): only a start while none is started opens the app; skipped once after an `onStop()` with `isChangingConfigurations` (a rotation, a fold, a theme switch), and when another of them is still started (going back to the `MainActivity` under a second instance or an approval screen, opened by a notification or the Server screen's pending-approvals button)
2. Reads `ServerConfig`; if Auto-start on app open is on and `mcpStartAllowed` holds (the rule of the Start button: stopped or failed start, accessibility enabled, listener settings allowed), and a screen of the app is still started, sends `ACTION_START` to `McpServerService`

---

## Threading Model

### Thread Assignments

| Thread/Dispatcher     | Responsibilities                                        |
|-----------------------|---------------------------------------------------------|
| Main Thread           | Compose UI, Activity lifecycle, AccessibilityService    |
|                       | node operations, `onAccessibilityEvent()`; the legacy call state listener's callbacks (main executor, `CallsPlatform.registerCallStateListener`) |
| Dispatchers.IO        | DataStore reads/writes, Ktor server startup, network I/O, file operations (SAF), contacts provider calls (`AndroidContactsPlatform`), SMS provider and `SmsManager` calls (`AndroidSmsPlatform`), Telecom, Telephony and call log calls (`AndroidCallsPlatform`, `AndroidCallLogPlatform`), calendar provider calls (`AndroidCalendarPlatform`) and the keyed contacts and calendar writes, `place_call` and `send_sms` (`IdempotencyStore`) |
| Dispatchers.Default   | Screenshot JPEG encoding, accessibility tree parsing    |
| Ktor Netty threads    | HTTP request handling (NIO event loop)                  |
| Shell threads         | Per running shell process a daemon output reader (`shell-pump-<id>`); for app and `su` commands also a daemon exit waiter (`shell-wait`), and for commands run through Shizuku's process API a daemon exit waiter (`shell-shizuku-exit-<id>`) that reads the wrapper's stderr to its end; a short-lived `shell-su-kill` thread per `su` kill |

### Coroutine Scopes

| Component             | Scope                      | Lifecycle                    |
|-----------------------|---------------------------|------------------------------|
| MainViewModel         | `viewModelScope`          | ViewModel lifecycle          |
| McpServerService      | Custom `CoroutineScope`   | Service onCreate to onDestroy|
| McpAccessibilityService| Custom `CoroutineScope`  | Service lifecycle            |
| ArcTunnelEnrollService | Custom `CoroutineScope` (IO) | Service start to the end of the last request |
| ArcTunnelProvider session | Custom `CoroutineScope` (IO + handler) | Tunnel start to stop (per session) |
| ShellProcessManagerImpl | Custom `CoroutineScope` (IO + `SupervisorJob` + exception handler) | App process (singleton); its children are cancelled at server stop |
| McpServerStarterImpl  | Custom `CoroutineScope` (IO + `SupervisorJob`) | App process (singleton); turns OAuth on and starts or restarts the server for the "Register with" buttons, and finishes even when the screen that asked is gone |
| IdempotencyStore      | Custom `CoroutineScope` (IO + `SupervisorJob`) | App process (singleton); runs each keyed contacts and calendar write, `place_call` and `send_sms` once, a block not started yet is cancelled when its last caller leaves or the server stops |
| StarPromptUsageRecorder | Custom `CoroutineScope` (IO + `SupervisorJob`) | App process (singleton); records a day with a successful tool call for the GitHub star card, at most one write per day, off the tool call's thread |

### Thread Safety

- SDK `Server` tool registry: thread-safe (managed by MCP SDK)
- `McpAccessibilityService.instance`: `@Volatile` singleton
- `McpNotificationListenerService.instance`: `@Volatile` singleton
- `McpServer.running`: `AtomicBoolean`
- `InFlightToolCalls` (the running tool calls a `notifications/cancelled` can cancel): `synchronized`
- `InactivityTimer` (the running tool calls and shell commands, the time of the last one and the pending alarm): `synchronized`; its callback runs outside the lock, once per server run
- `IdempotencyStore` (the keyed contacts and calendar writes, `place_call` and `send_sms`): `synchronized` map, waiter counts and state changes; each entry's state (pending, started, cancelled) changes only by compare-and-set, under that lock
- `ShellProcessTable`, `ShellProcess` and `ShellOutputBuffer`: `synchronized`
- `ShizukuShellBackend`: `Mutex` around bind, spawn and release, and around `ShizukuHelperFailures`, which remembers that the helper did not start; connection callbacks act only for the current binding
- `ShizukuProcessShells`: `ConcurrentHashMap` of running commands; each stops once (`AtomicBoolean`)
- `ElevationApprovalCoordinatorImpl`: `ConcurrentHashMap` of pending answers plus a `StateFlow` of pending requests
- `AppScreens` (the started `MainActivity` instances and approval screens, for Auto-start on app open): main thread only (`@MainThread`), fed by activity lifecycle callbacks
- Accessibility node access: Must be on main thread (Android requirement)

---

## Data Flow: MCP Request

```mermaid
sequenceDiagram
    participant Client as MCP Client
    participant Ktor as Ktor Netty (IO threads)
    participant Auth as BearerTokenAuth Plugin
    participant Route as McpStatelessTransport (/mcp)
    participant SDK as SDK Server (MCP Kotlin SDK)
    participant Tool as Tool Handler
    participant Acc as AccessibilityService (Main Thread)

    Client->>Ktor: HTTP(S) POST /mcp<br/>Authorization: Bearer <token><br/>{"method":"tools/call","params":{"name":"android_tap",...}}
    Ktor->>Auth: Forward request
    Auth->>Auth: Extract Bearer token<br/>Constant-time compare
    alt Invalid token
        Auth-->>Client: 401 Unauthorized
    end
    Auth->>Route: Authenticated request
    Route->>SDK: A session of its own per POST<br/>StreamableHttpServerTransport (JSON-only, no SSE)
    SDK->>SDK: Route by method ("tools/call")<br/>Extract tool name + arguments<br/>Look up registered tool
    SDK->>Tool: Execute tool lambda
    Tool->>Acc: withContext(Dispatchers.Main)<br/>dispatchGesture / performAction / ...
    Acc->>Acc: Perform action on Android UI
    Acc-->>Tool: Success / Failure
    Tool-->>SDK: CallToolResult<br/>(TextContent or ImageContent)
    SDK-->>Ktor: JSON-RPC response via transport
    Ktor-->>Client: HTTP 200 + JSON body
```

### Tool Call Cancellation

A tool call runs in its HTTP request's coroutine. Ktor does not cancel it when the client goes away, so the endpoint cancels it when the Netty channel of the request (the connection, or the HTTP/2 stream) closes. The SDK cannot match a `notifications/cancelled` (another POST, another session) to the call it names, so every running call is tracked in `InFlightToolCalls` by its caller (the SHA-256 of the bearer credential, or `open` without one) and JSON-RPC id.

```mermaid
sequenceDiagram
    participant Client as MCP Client
    participant Route as McpStatelessTransport (/mcp)
    participant Calls as InFlightToolCalls
    participant Tool as Tool Handler

    Client->>Route: POST tools/call (id 7)
    Route->>Tool: Run in the request's coroutine
    Tool->>Calls: Track (caller, 7)
    alt Client closes the request
        Route->>Tool: Netty channel closed: cancel the request
        Tool->>Calls: Untrack
        Note over Client,Tool: Nothing is answered
    else Client sends notifications/cancelled
        Client->>Route: POST notifications/cancelled (requestId 7)
        Route-->>Client: 202 Accepted
        Route->>Calls: Cancel (caller, 7)
        Calls->>Tool: Cancel, only when exactly one call of the caller has id 7
        Tool->>Calls: Untrack
        Tool-->>Client: isError result "The client cancelled this tool call"
    end
```

### Elevated Shell Command

```mermaid
sequenceDiagram
    participant C as MCP Client
    participant T as shell_exec or shell_start
    participant A as ShellCommandAuthorizer
    participant U as User on the phone
    participant M as ShellProcessManager
    participant S as ElevatedShellSelector
    participant B as Shizuku helper, Shizuku process API or su
    C->>T: tools/call with elevated true and a justification
    T->>A: authorize the command
    A->>A: blocklist, elevation switch, auto-allow, allowlist
    alt approval needed
        A->>U: approval notification (Approve and Deny need the phone unlocked, a tap opens the modal)
        U-->>A: approve, deny, dismiss, or no answer before the timeout
    end
    A-->>T: grant, or refusal (refusals are logged)
    T->>M: start the command with its grant
    M->>S: select the elevated backend
    S-->>M: Shizuku when ready, else su, else refusal
    M->>B: spawn the launch script
    B-->>M: header (process group, uid), output, exit code
    M->>B: kill what is left in the process group
    M-->>T: page (state, exit code, output)
    T-->>C: JSON result after the untrusted-content warning
    M->>B: release the backend
    Note over M,B: the Shizuku helper is unbound when no elevated Shizuku process remains
    Note over M,B: a helper not started within 10 seconds switches Shizuku to its process API until the Shizuku app changes, or until Shizuku or the app restarts when its version cannot be read
```

---

## Security Model

### HTTPS (Optional Transport Security)

- When HTTPS is enabled, all traffic encrypted with TLS 1.2+
- Self-signed or custom certificate (when HTTPS is enabled)
- HTTP by default; HTTPS available as optional toggle in settings
- Certificate stored in app-private directory

### Combined Authentication (dual-accept)

- The global Application-level `McpAuthPlugin` authorizes a `/mcp` request when it presents the static bearer token OR a valid issued OAuth access token. Two independent toggles control it: `bearer_token_enabled` (default true) and `oauth_enabled` (default true).
- Auth is required iff at least one toggle is on; with BOTH off the server is OPEN (explicit — the UI shows a warning and a confirm dialog before the last method is disabled). An enabled-but-empty bearer fails CLOSED (401).
- Bearer token validated with constant-time comparison; auto-generated (UUID) once on first launch (existing tokens preserved on upgrade), persisted in DataStore. The enabled flags are decoupled from the value (disabling keeps the value; enabling with an empty value auto-generates one). A one-time migration initializes `bearer_token_enabled` from whether a non-empty token already existed.
- A 401 carries `WWW-Authenticate: Bearer resource_metadata="…/.well-known/oauth-protected-resource/mcp"` ONLY when OAuth is enabled (triggers Claude's discovery).

### OAuth 2.1 Authorization Server (self-contained)

- New components live under `mcp/oauth/`: `OAuthPolicy` (redirect allowlist, CIMD document and redirect rules, loopback detection, client logo policy, resource matching, TTL/cap/download constants), `Pkce` (S256), `JwtTokenService(Impl)` (HS256 issue/verify, memoized algorithm), `OAuthClientRepository(Impl)` (persisted registry in a dedicated `oauth_clients` DataStore with an in-memory snapshot), `AuthorizationCodeStore(Impl)` (single-use 60s codes), `OAuthApprovalCoordinator(Impl)` (number-match pending approvals), `OAuthMetadata` (RFC 9728/8414 docs), `OAuthRoutes` (the HTTP endpoints), `OAuthAccessValidator` (the `/mcp` token check, shared by server and tests), `LogoUrlPolicy` (SSRF guard for client-logo rendering), `OAuthConnectors` (the app table behind both the redirect allowlist and the CIMD document domains), `ClientMetadataDocuments` (CIMD download and checks), `OAuthHttpFetcher` / `OkHttpOAuthHttpFetcher` (guarded downloads of CIMD documents and logos) with `PublicAddresses` (RFC 6890 special-use address filter), `ConsentLogo` (the logo embedded in the consent page). `RequestBaseUrl` derives the per-request public base URL (used by OAuth metadata/`aud` and the share-content links).
- The app is both Authorization Server and Resource Server, so tokens are HS256-signed with a device-held secret (no JWKS). Access TTL 24h, refresh TTL 90d, code TTL 60s; both tokens carry `aud` = `<base>/mcp` and `client_id`, and for a CIMD client the `connection_id` of its login.

```mermaid
sequenceDiagram
    participant C as Claude.ai
    participant S as MCP Server
    participant D as App domain (claude.ai)
    participant U as User (device)
    C->>S: POST /mcp (no token)
    S-->>C: 401 + WWW-Authenticate (resource_metadata)
    C->>S: GET /.well-known/oauth-protected-resource/mcp
    C->>S: GET /.well-known/oauth-authorization-server
    alt CIMD (client_id_metadata_document_supported)
        C->>S: GET /authorize (client_id = document URL, PKCE S256, resource)
        S->>D: GET document (guarded download)
        D-->>S: client metadata (client_id, client_name, redirect_uris)
    else DCR (Gemini, older connections)
        C->>S: POST /register (DCR)
        S-->>C: 201 client_id
        C->>S: GET /authorize (client_id, PKCE S256, resource)
    end
    S->>S: createPending (2-digit code)
    S-->>C: consent page (polls /authorize/status)
    U->>S: approve in-app (match code)
    C->>S: GET /authorize/status
    S-->>C: redirect with code
    C->>S: POST /token (code_verifier, resource)
    S-->>C: access + refresh JWT
    C->>S: POST /mcp (Bearer access)
    S->>S: verify sig + aud + client (and CIMD connection) in registry
    S-->>C: 200 (tools)
```

### Network Binding (Exposure Control)

- Default: `127.0.0.1` (localhost only, requires `adb forward`)
- Optional: `0.0.0.0` (all interfaces, with security warning)
- Optional: a specific IP of the device (IPv4 or IPv6, not IPv6 link-local, without a zone index; the main listener listens on that address only, so normally only its network reaches it, while an enabled tunnel adds its own listener on 127.0.0.1; the same warning). `McpListenerRules` checks it against the device's addresses: the UI disables Start with the error on the field, ADB and boot starts fail fast with the same error
- Cloudflare and ngrok forward to `http://localhost:<tunnel local port>`. The main listener serves them when it already holds 127.0.0.1 on that port with plain HTTP (Localhost, Network, or the specific IP 127.0.0.1); otherwise a plain HTTP listener of its own on `127.0.0.1:<tunnel local port>` does, with the same application and authentication. With HTTPS on, that port must differ from the server port on such a binding (`McpListenerRules`)
- The main listener or the Cloudflare/ngrok loopback listener failing to bind fails the start at once, naming its address; no retries (the free E2E tunnel's own listener keeps its retries)
- No external firewall; relies on Android's app sandbox, the network-binding choice (loopback by default), and the combined auth. When both auth methods are disabled, the network binding is the only remaining layer — stay on loopback unless you trust the network.

---

## Configuration Flow

```mermaid
flowchart TB
    User["User (UI)"]
    User --> VM["MainViewModel"]
    VM -->|"updatePort(), updateBindingAddress(), etc."| Repo["SettingsRepository (interface)"]
    Repo --> Impl["SettingsRepositoryImpl\n(DataStore&lt;Preferences&gt;)"]
    Impl -->|"Persists to DataStore file\nEmits via serverConfig: Flow&lt;ServerConfig&gt;"| DS[(DataStore)]
    DS -->|"config = serverConfig.first()"| SvcRead["McpServerService\n(reads on start)"]
    SvcRead --> McpServer["McpServer\n(uses config for Ktor setup)"]
```

Most settings are read at server start, and changing them requires a restart (the UI
disables those fields while the server runs). Settings that tools read each time they
run apply at once: for example the file tools' size limit, the download settings, the
storage location permissions, the Privacy Mode settings and the shell settings.

---

## Permission Model

| Permission               | Type          | How Granted                        | Required For              |
|--------------------------|---------------|------------------------------------|---------------------------|
| INTERNET                 | Normal        | Auto-granted (manifest)            | HTTP server               |
| FOREGROUND_SERVICE       | Normal        | Auto-granted (manifest)            | Foreground services       |
| FOREGROUND_SERVICE_DATA_SYNC | Normal    | Auto-granted (manifest)            | Free E2E tunnel enrollment service |
| RECEIVE_BOOT_COMPLETED   | Normal        | Auto-granted (manifest)            | Auto-start on boot        |
| QUERY_ALL_PACKAGES       | Normal        | Auto-granted (manifest)            | Listing installed apps    |
| KILL_BACKGROUND_PROCESSES| Normal        | Auto-granted (manifest)            | Closing background apps   |
| com.android.alarm.permission.SET_ALARM | Normal | Auto-granted (manifest)  | Alarm and timer intents   |
| POST_NOTIFICATIONS       | Runtime (13+) | System dialog                      | Foreground notifications  |
| Accessibility Service    | Special       | User enables in Settings           | UI introspection/actions  |
| AccessibilityService takeScreenshot | Special | User enables in Settings | Screenshots (Android 11+) |
| CAMERA                   | Runtime       | System dialog                      | Camera photo/video tools  |
| RECORD_AUDIO             | Runtime       | System dialog                      | Video recording with audio|
| ACCESS_FINE_LOCATION     | Runtime       | System dialog                      | Device location tool      |
| ACCESS_COARSE_LOCATION   | Runtime       | Declared (implied by FINE)         | Device location fallback  |
| READ_CONTACTS            | Runtime       | System dialog (with WRITE_CONTACTS) | Contacts tools (both needed) |
| WRITE_CONTACTS           | Runtime       | System dialog (with READ_CONTACTS) | Contacts tools (both needed) |
| READ_PHONE_STATE         | Runtime       | System dialog (Phone, with the other calls permissions) | Calls tools and call events (all five needed) |
| CALL_PHONE               | Runtime       | System dialog (Phone)              | Calls tools and call events (all five needed) |
| ANSWER_PHONE_CALLS       | Runtime       | System dialog (Phone)              | Calls tools and call events (all five needed) |
| READ_CALL_LOG            | Runtime       | System dialog (Call logs)          | Calls tools and call events (all five needed) |
| READ_PHONE_NUMBERS       | Runtime       | System dialog (Phone)              | Calls tools and call events (all five needed) |
| READ_SMS                 | Runtime       | System dialog (SMS, with the other SMS permissions) | SMS tools and SMS events (all three needed) |
| SEND_SMS                 | Runtime       | System dialog (SMS)                | SMS tools and SMS events (all three needed) |
| RECEIVE_SMS              | Runtime       | System dialog (SMS)                | SMS tools and SMS events (all three needed) |
| READ_CALENDAR            | Runtime       | System dialog (with WRITE_CALENDAR) | Calendar tools (both needed) |
| WRITE_CALENDAR           | Runtime       | System dialog (with READ_CALENDAR) | Calendar tools (both needed) |
| SAF tree URI permissions | Special       | User grants via system file picker | File operations per storage location |
| Notification Listener    | Special       | User enables in Settings > Notification access | Reading/interacting with notifications |
| moe.shizuku.manager.permission.API_V23 | Runtime (Shizuku) | Shizuku app, or Settings → Shell → Grant access | Elevated shell commands through Shizuku (optional) |
| su grant                 | Root manager  | Root manager prompt on first use   | Elevated shell commands through su (optional) |

---

## Multi-Window Accessibility Architecture

The application uses Android's multi-window accessibility API (`AccessibilityService.getWindows()`) to enumerate and introspect **all** interactive windows on screen, not just the foreground app. This enables the MCP client to see and interact with system dialogs, permission popups, IME keyboards, and accessibility overlays.

### Window Discovery Flow

```mermaid
flowchart TB
    Service["McpAccessibilityService"]
    Service -->|"getWindows()"| Windows["List<AccessibilityWindowInfo>"]
    Windows --> ForEach["For each window"]
    ForEach -->|"window.root"| Root["AccessibilityNodeInfo (root)"]
    Root -->|"parseTree(root, 'root_w{windowId}')"| Tree["AccessibilityNodeData tree"]
    Tree --> WD["WindowData(windowId, type, pkg, title, activity, layer, focused, tree)"]
    WD --> Result["MultiWindowResult(windows, degraded=false)"]

    Service -->|"getWindows() fails/empty"| Fallback["rootInActiveWindow"]
    Fallback -->|"parseTree(root, 'root_w{rootNode.windowId}')"| FallbackTree["AccessibilityNodeData tree"]
    FallbackTree --> FallbackWD["WindowData(windowId=rootNode.windowId, ...)"]
    FallbackWD --> DegradedResult["MultiWindowResult(windows, degraded=true)"]
```

### Key Data Types

| Type | Description |
|------|-------------|
| `WindowData` | Window metadata (ID from `AccessibilityWindowInfo.getId()`, type, package, title, activity, layer, focused) plus the parsed `AccessibilityNodeData` tree |
| `MultiWindowResult` | List of `WindowData` plus a `degraded` flag indicating fallback to single-window mode |

### Node ID Uniqueness

Node IDs are deterministic hashes generated from the node's properties and parent chain. The `rootParentId` passed to `parseTree()` (e.g., `"root_w42"`) is the root of the hash chain, so identical nodes in different windows produce different IDs. The window ID is not appended as a visible suffix — it influences the hash internally. Example: `node_a1b2` (not `node_a1b2_w42`).

The hash includes the bounds, so the app MUST NOT add or remove a window of its own per tool call: when a window is added or removed while a tool reads the screen, Android can report another window's offset, or empty bounds, for one node of that read, which changes its ID and those of its descendants, and a call with an ID read just before answers "not found". Measured on CI with stress loops: 4 and 11 misses in 5000 calls with the tool-call indicator added and removed per call, none in 10000 with it kept attached and shown or hidden with the view's alpha (with the window resizing to tool names of different widths about one call in three), and 2 in 5000 with it kept attached and hidden with `View.GONE`, which still creates and destroys the window's surface. `ToolCallIndicatorController` and `ToolCallIndicatorWindow` therefore attach the indicator's overlay once, hidden, while the server runs with the indicator on (turned off when the server stops or fails to start), and a tool call only changes the view's text and alpha.

The opt-in screen-awake window follows the same lifetime rule: attach once for the enabled server and accessibility connection, then toggle only its keep-screen-on flag. It never requests waking or unlocking the display, and sleep or keyguard cancels its pending hold. Android 14 checks a window's keep-screen-on flag before it commits the window's first draw, in the same pass, and runs no further pass for that commit, so `ScreenAwakeOverlay` applies a new hold's layout again, which makes Android run a pass that takes the hold: at a check a second after the hold, repeated every second until the window has been laid out, which its first draw follows, and once more a second later when the window was laid out only after the hold was set, since that first application can reach Android between the draw's report and its commit and be lost too. Ending the hold or closing the window cancels a pending check.

The banner uses the action texts in `McpToolDisplayNames.kt`, not the names from the MCP Tools settings page. For `open_app` it may show an installed app's display name from Android's package manager, with control characters and line breaks turned into spaces, Unicode format characters (category Cf) dropped except the zero-width joiner and non-joiner that scripts need, and a label longer than 48 characters cut to 48 plus "…" (`installedAppLabel`). It never shows the raw package id. `get_screen_state` shows "Taking a screenshot" on a fresh read, with no cursor, while its `include_screenshot` parameter is enabled and parses as true the way the tool parses it, a `"true"` string included. The overlay keeps each running call's app label separate, so finishing another call cannot change it.

### Degraded Mode

When `getWindows()` returns empty or fails, the system falls back to `rootInActiveWindow` (single-window mode). In this mode:
- A single `WindowData` is created with `windowId` set to `rootNode.windowId` (the system-assigned window ID of the active window)
- The window type is detected via `rootNode.window?.type` when available, defaulting to `APPLICATION` otherwise
- The `MultiWindowResult.degraded` flag is set to `true`
- The TSV output includes a `note:DEGRADED` line to inform the MCP client
- Action execution falls back to `getRootNode()` for node resolution

### Cross-Window Action Execution

When executing a node-based action (click, long-click, scroll-to-node):
1. The caller provides the `List<WindowData>` from the multi-window snapshot, each containing a `windowId` (from `AccessibilityWindowInfo.getId()`)
2. `performNodeAction()` calls `getAccessibilityWindows()` to get the live window list
3. For each `WindowData`, find the matching live `AccessibilityWindowInfo` by `getId()`
4. Get the window's root `AccessibilityNodeInfo`
5. Walk the live tree in parallel with the parsed tree to find the target node by matching the deterministic node ID
6. Perform the accessibility action on the live node

### Required Configuration

The accessibility service XML config (`accessibility_service_config.xml`) must include `FLAG_RETRIEVE_INTERACTIVE_WINDOWS` in the `accessibilityFlags` attribute for `getWindows()` to return results.

---

**End of ARCHITECTURE.md**
