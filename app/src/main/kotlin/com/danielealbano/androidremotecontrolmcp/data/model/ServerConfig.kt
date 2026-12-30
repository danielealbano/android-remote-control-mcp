package com.danielealbano.androidremotecontrolmcp.data.model

/**
 * Holds the MCP server configuration.
 *
 * All fields have sensible defaults matching the project specification.
 * The bearer token defaults to an empty string and is auto-generated
 * (UUID) on first read by [com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepositoryImpl].
 *
 * @property port The server port (1-65535).
 * @property bindingAddress The network binding address.
 * @property specificBindAddress The IP address literal the server binds to when [bindingAddress] is
 *   [BindingAddress.SPECIFIC], saved as typed (validated before the server starts).
 * @property tunnelLocalPort The loopback port Cloudflare and ngrok forward to (`http://localhost:<port>`): the main
 *   listener's when it already serves plain HTTP there, otherwise a plain HTTP listener of its own on 127.0.0.1.
 * @property bearerToken The bearer token for MCP request authentication.
 * @property autoStartOnBoot Whether to start the MCP server on device boot.
 * @property autoStartOnAppOpen Whether to start the MCP server each time the app comes to the foreground through its
 *   main screen, as [com.danielealbano.androidremotecontrolmcp.ui.AppScreens] counts it.
 * @property autoStopAfterInactivityMinutes Minutes without a tool call or a running shell command after which the
 *   server stops by itself (0, the default, never stops it).
 * @property toolCallIndicatorEnabled Whether to show an on-device overlay during MCP tool calls.
 * @property toolCallIndicatorWaitSeconds Seconds to keep the waiting indicator after the last tool call.
 * @property screenAwakeTimeoutSeconds Idle grace after MCP calls; zero disables keeping the screen awake.
 * @property httpsEnabled Whether HTTPS is enabled (disabled by default).
 * @property certificateSource The source of the HTTPS certificate.
 * @property certificateHostname The hostname for auto-generated certificates.
 * @property tunnelEnabled Whether remote access via tunnel is enabled.
 * @property tunnelProvider The tunnel provider type (free E2E tunnel, Cloudflare or ngrok).
 * @property ngrokAuthtoken The ngrok authtoken (required when using ngrok).
 * @property ngrokDomain The ngrok domain (optional, empty means auto-assigned).
 * @property cloudflareTunnelMode The Cloudflare tunnel mode (Free quick tunnel vs token-based named tunnel).
 * @property cloudflareTunnelToken The Cloudflare tunnel token (required when using token mode).
 * @property cloudflareTunnelExtraArgs Optional command-line arguments passed to `cloudflared tunnel`
 *   (placed before `run` in token mode).
 * @property cloudflareTunnelRunArgs Optional command-line arguments passed after `run --token` in token mode.
 * @property arcTunnelBaseAddress Base address of the free E2E tunnel service (`enroll.`, `connect.` and the
 *   tunnel domain `d.` are derived from it).
 * @property arcTunnelCtCheckEnabled Whether the Certificate Transparency check of the tunnel certificate runs.
 * @property arcTunnelStatusCheckEnabled Whether the status page of the public tunnel service is checked.
 * @property arcTunnelEdgeOverride Debug/E2E only: `host:port` the tunnel client dials instead of DNS (empty = none).
 * @property arcTunnelTrustedCaPem Debug/E2E only: PEM CA bundle trusted for the tunnel service (empty = system CAs).
 * @property fileSizeLimitMb File size limit for file operations (in MB).
 * @property allowHttpDownloads Whether HTTP (non-HTTPS) downloads are allowed.
 * @property allowUnverifiedHttpsCerts Whether unverified HTTPS certs are accepted for downloads.
 * @property blockLocalNetworkDownloads Whether `download_from_url` refuses to connect to local network addresses
 *   (loopback, unspecified, private LAN, link-local, CGNAT and IPv6 unique-local, including their
 *   IPv4-mapped / IPv4-compatible IPv6 forms). Off by default.
 * @property downloadTimeoutSeconds Download timeout in seconds.
 * @property deviceSlug Optional device identifier slug for tool name prefix
 *   (letters, digits, underscores; max 20 chars).
 * @property oauthEnabled Whether the self-contained OAuth 2.1 authorization server is enabled
 *   (default true). When enabled, `/mcp` additionally accepts issued OAuth access tokens.
 * @property bearerTokenEnabled Whether static bearer-token authentication is enabled (default true).
 *   Decoupled from the token value: disabling keeps the value; enabling with an empty value
 *   auto-generates a token.
 * @property publicUrlOverride Optional public base URL that pins the host used for OAuth metadata and
 *   share links (empty = auto-detect from the request).
 * @property hideFromRecents Whether to exclude the app from Android's Recent Apps / Overview screen.
 */
data class ServerConfig(
    val port: Int = DEFAULT_PORT,
    val bindingAddress: BindingAddress = BindingAddress.LOCALHOST,
    val specificBindAddress: String = "",
    val tunnelLocalPort: Int = DEFAULT_PORT,
    val bearerToken: String = "",
    val autoStartOnBoot: Boolean = false,
    val autoStartOnAppOpen: Boolean = false,
    val autoStopAfterInactivityMinutes: Int = AUTO_STOP_OFF,
    val toolCallIndicatorEnabled: Boolean = true,
    val toolCallIndicatorWaitSeconds: Int = DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS,
    val screenAwakeTimeoutSeconds: Int = DEFAULT_SCREEN_AWAKE_TIMEOUT_SECONDS,
    val httpsEnabled: Boolean = false,
    val certificateSource: CertificateSource = CertificateSource.AUTO_GENERATED,
    val certificateHostname: String = DEFAULT_CERTIFICATE_HOSTNAME,
    val tunnelEnabled: Boolean = false,
    val tunnelProvider: TunnelProviderType = TunnelProviderType.ARC_TUNNEL,
    val ngrokAuthtoken: String = "",
    val ngrokDomain: String = "",
    val cloudflareTunnelMode: CloudflareTunnelMode = CloudflareTunnelMode.FREE,
    val cloudflareTunnelToken: String = "",
    val cloudflareTunnelExtraArgs: String = "",
    val cloudflareTunnelRunArgs: String = "",
    val arcTunnelBaseAddress: String = DEFAULT_ARC_TUNNEL_BASE_ADDRESS,
    val arcTunnelCtCheckEnabled: Boolean = true,
    val arcTunnelStatusCheckEnabled: Boolean = true,
    val arcTunnelEdgeOverride: String = "",
    val arcTunnelTrustedCaPem: String = "",
    val fileSizeLimitMb: Int = DEFAULT_FILE_SIZE_LIMIT_MB,
    val allowHttpDownloads: Boolean = false,
    val allowUnverifiedHttpsCerts: Boolean = false,
    val blockLocalNetworkDownloads: Boolean = false,
    val downloadTimeoutSeconds: Int = DEFAULT_DOWNLOAD_TIMEOUT_SECONDS,
    val deviceSlug: String = "",
    val oauthEnabled: Boolean = true,
    val bearerTokenEnabled: Boolean = true,
    val publicUrlOverride: String = "",
    val toolPermissionsConfig: ToolPermissionsConfig = ToolPermissionsConfig(),
    val privacyModeConfig: PrivacyModeConfig = PrivacyModeConfig(),
    val hideFromRecents: Boolean = false,
    val shellConfig: ShellConfig = ShellConfig(),
) {
    /** The address the main listener binds to. */
    val bindHost: String
        get() = if (bindingAddress == BindingAddress.SPECIFIC) specificBindAddress.trim() else bindingAddress.address

    companion object {
        /** Default server port. */
        const val DEFAULT_PORT = 8080

        /** Default base address of the free E2E tunnel service. */
        const val DEFAULT_ARC_TUNNEL_BASE_ADDRESS = "arc-tunnel.io"

        /** Minimum valid port number. */
        const val MIN_PORT = 1

        /** Maximum valid port number. */
        const val MAX_PORT = 65535

        /**
         * Lowest port of the random tunnel local port of a fresh install, or of one whose HTTPS kept its Cloudflare or
         * ngrok tunnel off: the dynamic port range above the Linux ephemeral ports (32768-60999), which an outgoing
         * connection could be holding.
         */
        const val TUNNEL_LOCAL_PORT_RANDOM_MIN = 61000

        /** Highest port of the random tunnel local port (see [TUNNEL_LOCAL_PORT_RANDOM_MIN]). */
        const val TUNNEL_LOCAL_PORT_RANDOM_MAX = 65535

        /** Default hostname for auto-generated certificates. */
        const val DEFAULT_CERTIFICATE_HOSTNAME = "android-mcp.local"

        /** Default file size limit in megabytes. */
        const val DEFAULT_FILE_SIZE_LIMIT_MB = 50

        /** Minimum file size limit in megabytes. */
        const val MIN_FILE_SIZE_LIMIT_MB = 1

        /** Maximum file size limit in megabytes. */
        const val MAX_FILE_SIZE_LIMIT_MB = 500

        /** The auto-stop time that never stops the server. */
        const val AUTO_STOP_OFF = 0

        /** Default time to keep the tool-call indicator visible between calls, in seconds. */
        const val DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS = 15

        /** Minimum tool-call wait time; hides the indicator immediately. */
        const val MIN_TOOL_CALL_INDICATOR_WAIT_SECONDS = 0

        /** Maximum tool-call wait time, in seconds. */
        const val MAX_TOOL_CALL_INDICATOR_WAIT_SECONDS = 60

        /** Default download timeout in seconds. */
        const val DEFAULT_DOWNLOAD_TIMEOUT_SECONDS = 60

        /** Minimum download timeout in seconds. */
        const val MIN_DOWNLOAD_TIMEOUT_SECONDS = 10

        /** Maximum download timeout in seconds. */
        const val MAX_DOWNLOAD_TIMEOUT_SECONDS = 300

        /** Disabled by default; existing screen-lock behavior is preserved on upgrade. */
        const val DEFAULT_SCREEN_AWAKE_TIMEOUT_SECONDS = 0

        /** Minimum nonzero idle grace after the final MCP action, in seconds. */
        const val MIN_SCREEN_AWAKE_TIMEOUT_SECONDS = 60

        /** Maximum idle grace, in seconds (30 minutes). */
        const val MAX_SCREEN_AWAKE_TIMEOUT_SECONDS = 1800

        /** Shared range policy for persisted settings, input validation and runtime configuration. */
        fun isValidScreenAwakeTimeout(seconds: Int): Boolean =
            seconds == 0 || seconds in MIN_SCREEN_AWAKE_TIMEOUT_SECONDS..MAX_SCREEN_AWAKE_TIMEOUT_SECONDS

        /** Maximum length for device slug. */
        const val MAX_DEVICE_SLUG_LENGTH = 20

        /** Pattern for valid device slug characters (letters, digits, underscores). */
        val DEVICE_SLUG_PATTERN = Regex("^[a-zA-Z0-9_]*$")
    }
}
