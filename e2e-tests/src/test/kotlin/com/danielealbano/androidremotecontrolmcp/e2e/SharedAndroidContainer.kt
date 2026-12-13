package com.danielealbano.androidremotecontrolmcp.e2e

import kotlinx.coroutines.runBlocking

/**
 * Singleton that manages a single shared redroid container
 * for all E2E test classes.
 *
 * The container is lazily initialized on first access and reused
 * across all test classes. A JVM shutdown hook stops the container
 * when the test JVM exits.
 *
 * This avoids booting a separate Android container per test class,
 * reducing total E2E runtime significantly.
 */
object SharedAndroidContainer {
    /**
     * Path to the debug APK, relative to the project root.
     * Must be built before running E2E tests: `./gradlew assembleGmsDebug`
     */
    private const val APK_RELATIVE_PATH = "app/build/outputs/apk/gms/debug/app-gms-debug.apk"

    /**
     * Path to the compose test app APK, relative to the project root.
     * Built alongside the main APK via `./gradlew :compose-test-app:assembleDebug`.
     */
    private const val COMPOSE_TEST_APK_RELATIVE_PATH =
        "compose-test-app/build/outputs/apk/debug/compose-test-app-debug.apk"

    /**
     * Resolved absolute path to the APK, using the project root directory
     * passed as a system property from build.gradle.kts.
     */
    private val apkPath: String by lazy {
        val rootDir =
            System.getProperty("project.rootDir")
                ?: error("System property 'project.rootDir' not set. Run via Gradle.")
        "$rootDir/$APK_RELATIVE_PATH"
    }

    /**
     * Resolved absolute path to the compose test app APK.
     */
    private val composeTestApkPath: String by lazy {
        val rootDir =
            System.getProperty("project.rootDir")
                ?: error("System property 'project.rootDir' not set. Run via Gradle.")
        "$rootDir/$COMPOSE_TEST_APK_RELATIVE_PATH"
    }

    // Cached values set during successful initialization
    @Volatile
    private var cachedContainer: org.testcontainers.containers.GenericContainer<*>? = null

    @Volatile
    private var _mcpServerUrl: String? = null

    @Volatile
    private var _mcpClient: McpClient? = null

    @Volatile
    private var initError: Throwable? = null

    private val lock = Any()

    /**
     * Initialize the container and all derived values.
     * Called once on first access. Subsequent calls return cached values
     * or rethrow the initialization error.
     */
    private fun ensureInitialized() {
        if (isInitialized()) return

        synchronized(lock) {
            // Double-check inside lock
            if (isInitialized()) return

            try {
                println("[SharedAndroidContainer] Initializing shared container...")

                // Expose the fixture HTTP server port to the container BEFORE it starts
                // (Testcontainers requires exposeHostPorts before container start).
                org.testcontainers.Testcontainers.exposeHostPorts(FixtureHttpServer.FIXTURE_HTTP_PORT)

                val c = AndroidContainerSetup.createContainer()
                c.start() // ADB-based boot wait strategy runs inside start()

                // Install APK
                AndroidContainerSetup.installApk(apkPath)

                // Install calculator APK for E2E interaction tests
                AndroidContainerSetup.installCalculatorApk()

                // Install compose test app for accessibility tree refresh tests
                AndroidContainerSetup.installApk(composeTestApkPath)

                // Grant camera and microphone permissions for camera E2E tests
                AndroidContainerSetup.grantCameraPermissions()

                // Grant the contacts permissions for the contacts E2E tests (the tools register only with both)
                AndroidContainerSetup.grantContactsPermissions()

                // Grant the calls permissions for the calls E2E tests (the tools register only with all five)
                AndroidContainerSetup.grantCallsPermissions()

                // Grant the calendar permissions for the calendar E2E tests (the tools register only with both)
                AndroidContainerSetup.grantCalendarPermissions()

                // Configure server settings (binding 0.0.0.0, known bearer token)
                // NOTE: This step force-stops the app to flush DataStore, which disconnects
                // any accessibility service. Therefore, accessibility must be enabled AFTER
                // this step and after the app process is running.
                AndroidContainerSetup.configureServerSettings()

                // Start MCP server (activity + explicit service start)
                AndroidContainerSetup.startMcpServer()

                // Wait for server to be ready (polls HTTP POST to /mcp until responsive)
                val url = AndroidContainerSetup.getMcpServerUrl(c)
                AndroidContainerSetup.waitForServerReady(url)

                // Enable accessibility service AFTER the app is running.
                // The force-stop in configureServerSettings kills the process and
                // disconnects any previously-bound accessibility service. By enabling
                // after the server is running, the system can immediately bind.
                AndroidContainerSetup.enableAccessibilityService()

                // Create and connect the MCP client
                val client = McpClient(url, AndroidContainerSetup.E2E_BEARER_TOKEN)
                runBlocking { client.connect() }

                // Store all values atomically
                _mcpServerUrl = url
                _mcpClient = client
                cachedContainer = c

                println("[SharedAndroidContainer] Container fully initialized and MCP server ready at $url")
            } catch (e: Throwable) {
                initError = e
                throw e
            }
        }
    }

    /** True once the container is ready; otherwise rethrows the cached failure when initialization already failed. */
    private fun isInitialized(): Boolean {
        if (cachedContainer != null) return true
        initError?.let { throw it }
        return false
    }

    /**
     * The base URL of the MCP server, derived from the shared container.
     */
    val mcpServerUrl: String
        get() {
            ensureInitialized()
            return _mcpServerUrl!!
        }

    /**
     * A pre-configured McpClient using the shared container's URL and E2E bearer token.
     */
    val mcpClient: McpClient
        get() {
            ensureInitialized()
            return _mcpClient!!
        }

    /**
     * Ensures the accessibility service is connected, re-enabling it if necessary.
     *
     * Intended to be called from `@BeforeEach` in E2E test classes to recover
     * from transient accessibility service disconnections.
     */
    fun ensureAccessibilityService() {
        ensureInitialized()
        leakCheck()
        AndroidContainerSetup.ensureAccessibilityService()
    }

    /** Investigation only: our overlay windows and all windows before each test, with the calling class. */
    private fun leakCheck() {
        runCatching {
            val dump = AndroidContainerSetup.execAdb("shell", "dumpsys", "window", "windows")
            var ours = false
            var overlays = 0
            var total = 0
            for (line in dump.lines()) {
                if (line.startsWith("  Window #")) {
                    total++
                    ours = line.contains(AndroidContainerSetup.APP_PACKAGE)
                } else if (ours && (line.contains("ty=ACCESSIBILITY_OVERLAY") || line.contains("ty=2032 "))) {
                    overlays++
                }
            }
            val caller =
                Thread
                    .currentThread()
                    .stackTrace
                    .firstOrNull { it.className.contains(".e2e.") && !it.className.contains("SharedAndroidContainer") }
                    ?.className
                    ?.substringAfterLast('.') ?: "?"
            println("[LEAKCHECK] $caller overlays=$overlays windows=$total")
        }.onFailure { println("[LEAKCHECK] failed: ${it.message}") }
    }

    /**
     * Replaces the cached MCP client with a freshly connected one. Required after the
     * app process is killed (e.g. by a runtime-permission revoke): the cached client's
     * MCP session dies with the process, and later test classes read [mcpClient].
     */
    fun refreshMcpClient(): McpClient {
        ensureInitialized()
        synchronized(lock) {
            try {
                runBlocking { _mcpClient?.close() }
            } catch (_: Exception) {
                // Best-effort close of a dead session
            }
            val client = McpClient(mcpServerUrl, AndroidContainerSetup.E2E_BEARER_TOKEN)
            runBlocking { client.connect() }
            _mcpClient = client
            return client
        }
    }

    init {
        // Register JVM shutdown hook to stop the container when all tests complete.
        Runtime.getRuntime().addShutdownHook(
            Thread {
                cachedContainer?.let { c ->
                    println("[SharedAndroidContainer] Stopping shared container...")
                    AndroidContainerSetup.disconnectAdb()
                    if (c.isRunning) {
                        c.stop()
                    }
                    println("[SharedAndroidContainer] Shared container stopped")
                }
            },
        )
    }
}
