# Contributing

Thank you for your interest in contributing to Android Remote Control MCP!

## Licensing of contributions

By contributing to this project you agree that your contribution is licensed under the GNU General Public License
v3.0 or later, as stated in [LICENSE.md](LICENSE.md).

If your change adds or removes a dependency that ships in the app (a Gradle dependency, a Rust crate of
`vendor/ngrok-java/ngrok-java-native`, or a Go module of `vendor/cloudflared`), update
[THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) in the same pull request.

## Getting Started

1. Fork the repository
2. Create a feature branch: `git checkout -b feat/your-feature`
3. Make your changes following the project conventions
4. Ensure all checks pass: `make lint && make test-unit && make build`
5. Set up git to sign your commits, since `main` accepts only signed commits (if you need help, see [GitHub's guide](https://docs.github.com/en/authentication/managing-commit-signature-verification/signing-commits)). It's possible to have git sign every commit of this repository automatically, by running in your clone:

   ```bash
   git config user.signingkey <key>   # your GPG key ID, or the path of your SSH public key
   git config gpg.format ssh          # only when you sign with an SSH key
   git config commit.gpgsign true
   ```

   Without `--global`, these settings apply to this repository only.
6. Commit with descriptive messages, each one signed (e.g., `git commit -S -m "feat: add new MCP tool for ..."`, or a plain `git commit` with automatic signing on)
7. Open a pull request

## Development Conventions

- **Language**: Kotlin with Android (Jetpack Compose, Ktor)
- **Architecture**: Service-based with SOLID principles
- **Testing**: JUnit 5 + MockK (unit), Ktor testApplication (JVM integration), Testcontainers (E2E)
- **Linting**: ktlint + detekt
- **DI**: Hilt (Dagger-based)

See [docs/agents/PROJECT.md](docs/agents/PROJECT.md) for the complete project conventions.

---

## Requirements

### For Building
- **JDK 17** (e.g., [Eclipse Temurin](https://adoptium.net/))
- **Android SDK** with API 34 (Android 14)
- **Android NDK** (for cross-compiling native binaries; install via SDK Manager: `sdkmanager "ndk;<version>"`)
- **Gradle** 8.x (wrapper included, no global install needed)
- **Go** (for compiling cloudflared tunnel binary; install from [go.dev/dl](https://go.dev/dl/))
- **Rust/cargo 1.85 or newer** (for compiling the ngrok native library: ngrok 0.19 uses Rust edition 2024 and a
  format-4 `Cargo.lock`; install from [rustup.rs](https://rustup.rs/))
- **Maven** (for compiling ngrok Java library; install from [maven.apache.org](https://maven.apache.org/install.html))

### For Running
- Android device or emulator running **Android 13+** (API 33+), targeting **Android 14** (API 34)
- **adb** (Android Debug Bridge) for device/emulator management

### For E2E Tests
- **Podman** (rootful, for `redroid/redroid` Android container image)

Check all dependencies:
```bash
make check-deps
```

---

## Building

### Debug Build

```bash
make build
# APK: app/build/outputs/apk/debug/app-debug.apk
```

### Release Build

```bash
make build-release
# APK: app/build/outputs/apk/release/app-release.apk
```

For signed release builds, create `keystore.properties` in the project root:
```properties
storeFile=path/to/your.keystore
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

### Clean Build

```bash
make clean
```

---

## Testing

### Unit Tests

```bash
make test-unit
```

Runs JUnit 5 unit tests with MockK for mocking. Tests cover accessibility tree parsing, node finding, screenshot encoding, settings repository, network utilities, and all 93 MCP tool handlers.

### Integration Tests

```bash
make test-integration
```

Runs JVM-based integration tests using Ktor `testApplication` (no device or emulator required). Tests the full HTTP stack: authentication, JSON-RPC protocol, tool dispatch for all 18 tool categories, and error handling.

> **Note**: `NgrokTunnelIntegrationTest` needs `NGROK_AUTHTOKEN` and is skipped when it is not set or empty. To run it, copy `.env.example` to `.env` and set the token. The Makefile sources `.env` automatically.

### E2E Tests

```bash
make test-e2e
```

Requires rootful Podman. Starts a redroid Android container via Podman, installs the app, and performs real MCP tool calls. Includes:
- **Calculator test**: 7 + 3 = 10 via MCP tools (verifies full stack)
- **Screenshot test**: Capture with different quality settings
- **Error handling test**: Authentication, unknown tools, invalid params

### All Tests

```bash
make test
```

### Code Coverage

```bash
make coverage
```

Generates a Jacoco HTML report at `app/build/reports/jacoco/jacocoTestReport/html/index.html`. No minimum coverage is enforced; every change still needs its tests.

---

## Linting

```bash
# Check for issues
make lint

# Auto-fix issues
make lint-fix
```

Uses ktlint for code style and detekt for static analysis.

---

## Architecture

The application is a **service-based Android app** with three main components:

1. **McpAccessibilityService** - UI introspection, action execution, and screenshot capture via Android Accessibility APIs (`takeScreenshot()` on Android 11+)
2. **McpServerService** - Foreground service running the Ktor HTTP/HTTPS server
3. **MainActivity** - Jetpack Compose UI for configuration and control

```mermaid
graph TB
    Client["MCP Client (AI Model)"]
    Client -->|"HTTP/HTTPS POST /mcp + Bearer Token"| McpServer

    subgraph Device["Android Device"]
        subgraph McpServerService["McpServerService (Foreground Service)"]
            McpServer["McpServer (Ktor)"]
            McpServer -->|"Streamable HTTP /mcp"| SDK["SDK Server (MCP Kotlin SDK)"]
            SDK -->|"93 MCP Tools"| Tools["Tool Handlers"]
            TunnelMgr["TunnelManager (optional)"]
            TunnelMgr -->|"Cloudflare / ngrok"| PublicURL["Public HTTPS URL"]
        end

        subgraph Accessibility["McpAccessibilityService"]
            TreeParser["AccessibilityTreeParser"]
            ElemFinder["ElementFinder"]
            ActionExec["ActionExecutor"]
            ScreenEnc["ScreenshotEncoder"]
        end

        subgraph Storage["Storage & App Services"]
            StorageProv["StorageLocationProvider"]
            FileOps["FileOperationProvider"]
            AppMgr["AppManager"]
        end

        subgraph CameraSvc["Camera Services"]
            CamProv["CameraProvider\n(CameraX)"]
        end

        subgraph IntentSvc["Intent Services"]
            IntentDisp["IntentDispatcher"]
        end

        subgraph NotifSvc["Notification Services"]
            NotifProv["NotificationProvider"]
            NotifListener["McpNotificationListenerService"]
        end

        subgraph LocSvc["Location Services"]
            LocProv["LocationProvider"]
        end

        MainActivity["MainActivity (Compose UI)"]

        Tools --> Accessibility
        Tools --> Storage
        Tools --> CameraSvc
        Tools --> IntentSvc
        Tools --> NotifSvc
        Tools --> LocSvc
        MainActivity -->|"StateFlow (status)"| McpServerService
    end
```

See [docs/agents/ARCHITECTURE.md](docs/agents/ARCHITECTURE.md) for detailed architecture documentation.
