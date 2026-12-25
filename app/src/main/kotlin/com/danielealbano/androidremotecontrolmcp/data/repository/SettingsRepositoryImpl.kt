package com.danielealbano.androidremotecontrolmcp.data.repository

import android.util.Log
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.AvailableUpdate
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinPermissions
import com.danielealbano.androidremotecontrolmcp.data.model.CertificateSource
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.RedactionMode
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.CERTIFICATE_HOSTNAME_EMPTY
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.CERTIFICATE_HOSTNAME_INVALID
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.DEVICE_SLUG_INVALID
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.DEVICE_SLUG_TOO_LONG
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.DOWNLOAD_TIMEOUT_OUT_OF_RANGE
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.FILE_SIZE_LIMIT_OUT_OF_RANGE
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.PORT_OUT_OF_RANGE
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.URL_INVALID
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.URL_NOT_HTTP
import com.danielealbano.androidremotecontrolmcp.data.model.ToolPermissionsConfig
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URL
import java.util.UUID
import javax.inject.Inject
import kotlin.random.Random

// Preferences keys and shared constants for SettingsRepositoryImpl (file-private; referenced unqualified).
private const val TAG = "MCP:SettingsRepo"
private const val MAX_LOC_ID_LEN = 200
private const val JWT_SECRET_BYTES = 32
private val CONTROL_CHAR_REGEX = Regex("[\\p{Cntrl}]")

private fun sanitizeLocationId(locationId: String) = locationId.take(MAX_LOC_ID_LEN).replace(CONTROL_CHAR_REGEX, "")

private val PORT_KEY = intPreferencesKey("port")
internal val BINDING_ADDRESS_KEY = stringPreferencesKey("binding_address")
private val SPECIFIC_BIND_ADDRESS_KEY = stringPreferencesKey("specific_bind_address")
private val TUNNEL_LOCAL_PORT_KEY = intPreferencesKey("tunnel_local_port")
private val BEARER_TOKEN_KEY = stringPreferencesKey("bearer_token")
private val BEARER_TOKEN_INITIALIZED_KEY = booleanPreferencesKey("bearer_token_initialized")
private val OAUTH_ENABLED_KEY = booleanPreferencesKey("oauth_enabled")
private val BEARER_TOKEN_ENABLED_KEY = booleanPreferencesKey("bearer_token_enabled")
private val BEARER_TOKEN_ENABLED_INITIALIZED_KEY =
    booleanPreferencesKey("bearer_token_enabled_initialized")
private val PUBLIC_URL_OVERRIDE_KEY = stringPreferencesKey("public_url_override")
private val JWT_SIGNING_SECRET_KEY = stringPreferencesKey("jwt_signing_secret")
private val AUTO_START_KEY = booleanPreferencesKey("auto_start_on_boot")
private val HIDE_FROM_RECENTS_KEY = booleanPreferencesKey("hide_from_recents")
private val SERVER_RUNNING_KEY = booleanPreferencesKey("server_running")
private val HTTPS_ENABLED_KEY = booleanPreferencesKey("https_enabled")
internal val CERTIFICATE_SOURCE_KEY = stringPreferencesKey("certificate_source")
private val CERTIFICATE_HOSTNAME_KEY = stringPreferencesKey("certificate_hostname")
private val TUNNEL_ENABLED_KEY = booleanPreferencesKey("tunnel_enabled")
internal val TUNNEL_PROVIDER_KEY = stringPreferencesKey("tunnel_provider")
private val NGROK_AUTHTOKEN_KEY = stringPreferencesKey("ngrok_authtoken")
private val NGROK_DOMAIN_KEY = stringPreferencesKey("ngrok_domain")
internal val CLOUDFLARE_TUNNEL_MODE_KEY = stringPreferencesKey("cloudflare_tunnel_mode")
private val CLOUDFLARE_TUNNEL_TOKEN_KEY = stringPreferencesKey("cloudflare_tunnel_token")
private val TUNNEL_PROVIDER_MIGRATED_KEY = booleanPreferencesKey("tunnel_provider_migrated")
internal val FILE_SIZE_LIMIT_KEY = intPreferencesKey("file_size_limit_mb")
internal val FILE_SIZE_LIMIT_UNLIMITED_KEY = booleanPreferencesKey("file_size_limit_unlimited")
internal val DOWNLOAD_TIMEOUT_KEY = intPreferencesKey("download_timeout_seconds")
internal val DOWNLOAD_TIMEOUT_UNLIMITED_KEY = booleanPreferencesKey("download_timeout_unlimited")
private val DEVICE_SLUG_KEY = stringPreferencesKey("device_slug")
private val AUTHORIZED_LOCATIONS_KEY = stringPreferencesKey("authorized_storage_locations")
private val BUILTIN_LOCATION_PERMISSIONS_KEY = stringPreferencesKey("builtin_location_permissions")
private val EVENT_CHANNEL_CONFIG_KEY = stringPreferencesKey("event_channel_config")
internal val PRIVACY_MODE_CONFIG_KEY = stringPreferencesKey("privacy_mode_config")
private val PRIVACY_BENCHMARK_SECONDS_KEY = stringPreferencesKey("privacy_benchmark_estimate_seconds")
private val PRIVACY_CARD_DISMISSED_KEY = booleanPreferencesKey("privacy_mode_card_home_dismissed")
private val REGISTER_CARD_DISMISSED_KEY = booleanPreferencesKey("register_card_home_dismissed")
private val AUTO_UPDATE_CHECK_ENABLED_KEY = booleanPreferencesKey("auto_update_check_enabled")
private val AVAILABLE_UPDATE_VERSION_KEY = stringPreferencesKey("available_update_version")
private val AVAILABLE_UPDATE_URL_KEY = stringPreferencesKey("available_update_url")
private val NOTIFIED_UPDATE_VERSION_KEY = stringPreferencesKey("notified_update_version")
private val LAST_AUTO_CHECK_AT_KEY = longPreferencesKey("last_auto_update_check_at_millis")

/**
 * Regex pattern for valid hostnames.
 *
 * Allows labels of letters, digits, and hyphens separated by dots.
 * Each label must start and end with an alphanumeric character.
 * Maximum total length is 253 characters per RFC 1035.
 */
private val HOSTNAME_PATTERN =
    Regex(
        "^(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)*" +
            "[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$",
    )

// Non-override helpers extracted to top-level (file-private) to keep the class within detekt LargeClass.

/**
 * Maps raw [Preferences] to a [ServerConfig] instance, applying defaults
 * for any missing keys.
 */
@Suppress("CyclomaticComplexMethod")
private fun mapPreferencesToServerConfig(prefs: Preferences): ServerConfig =
    ServerConfig(
        port = prefs[PORT_KEY] ?: ServerConfig.DEFAULT_PORT,
        bindingAddress = readBindingAddress(prefs),
        specificBindAddress = prefs[SPECIFIC_BIND_ADDRESS_KEY] ?: "",
        // Set once by ensureAuthModelMigrated; until then the server port, as for an existing install
        tunnelLocalPort = prefs[TUNNEL_LOCAL_PORT_KEY] ?: prefs[PORT_KEY] ?: ServerConfig.DEFAULT_PORT,
        bearerToken = prefs[BEARER_TOKEN_KEY] ?: "",
        autoStartOnBoot = prefs[AUTO_START_KEY] ?: false,
        autoStopAfterInactivityMinutes = prefs[AUTO_STOP_MINUTES_KEY] ?: ServerConfig.AUTO_STOP_OFF,
        toolCallIndicatorEnabled = prefs[TOOL_CALL_INDICATOR_ENABLED_KEY] ?: true,
        toolCallIndicatorWaitSeconds =
            prefs[TOOL_CALL_INDICATOR_WAIT_SECONDS_KEY] ?: ServerConfig.DEFAULT_TOOL_CALL_INDICATOR_WAIT_SECONDS,
        toolCallIndicatorWaitUnlimited = prefs[TOOL_CALL_INDICATOR_WAIT_UNLIMITED_KEY] ?: false,
        httpsEnabled = prefs[HTTPS_ENABLED_KEY] ?: false,
        certificateSource = readCertificateSource(prefs),
        certificateHostname =
            prefs[CERTIFICATE_HOSTNAME_KEY]
                ?: ServerConfig.DEFAULT_CERTIFICATE_HOSTNAME,
        tunnelEnabled = prefs[TUNNEL_ENABLED_KEY] ?: false,
        tunnelProvider = readTunnelProvider(prefs),
        ngrokAuthtoken = prefs[NGROK_AUTHTOKEN_KEY] ?: "",
        ngrokDomain = prefs[NGROK_DOMAIN_KEY] ?: "",
        cloudflareTunnelMode = readCloudflareTunnelMode(prefs),
        cloudflareTunnelToken = prefs[CLOUDFLARE_TUNNEL_TOKEN_KEY] ?: "",
        cloudflareTunnelExtraArgs = prefs[CLOUDFLARE_TUNNEL_EXTRA_ARGS_KEY] ?: "",
        cloudflareTunnelRunArgs = prefs[CLOUDFLARE_TUNNEL_RUN_ARGS_KEY] ?: "",
        arcTunnelBaseAddress = prefs[ARC_TUNNEL_BASE_ADDRESS_KEY] ?: ServerConfig.DEFAULT_ARC_TUNNEL_BASE_ADDRESS,
        arcTunnelCtCheckEnabled = prefs[ARC_TUNNEL_CT_CHECK_ENABLED_KEY] ?: true,
        arcTunnelStatusCheckEnabled = prefs[ARC_TUNNEL_STATUS_CHECK_ENABLED_KEY] ?: true,
        arcTunnelEdgeOverride = prefs[ARC_TUNNEL_EDGE_OVERRIDE_KEY] ?: "",
        arcTunnelTrustedCaPem = prefs[ARC_TUNNEL_TRUSTED_CA_PEM_KEY] ?: "",
        fileSizeLimitMb = prefs[FILE_SIZE_LIMIT_KEY] ?: ServerConfig.DEFAULT_FILE_SIZE_LIMIT_MB,
        fileSizeLimitUnlimited = prefs[FILE_SIZE_LIMIT_UNLIMITED_KEY] ?: false,
        allowHttpDownloads = prefs[ALLOW_HTTP_DOWNLOADS_KEY] ?: false,
        allowUnverifiedHttpsCerts = prefs[ALLOW_UNVERIFIED_HTTPS_KEY] ?: false,
        blockLocalNetworkDownloads = prefs[BLOCK_LOCAL_NETWORK_DOWNLOADS_KEY] ?: false,
        downloadTimeoutSeconds =
            prefs[DOWNLOAD_TIMEOUT_KEY]
                ?: ServerConfig.DEFAULT_DOWNLOAD_TIMEOUT_SECONDS,
        downloadTimeoutUnlimited = prefs[DOWNLOAD_TIMEOUT_UNLIMITED_KEY] ?: false,
        deviceSlug = prefs[DEVICE_SLUG_KEY] ?: "",
        oauthEnabled = prefs[OAUTH_ENABLED_KEY] ?: true,
        bearerTokenEnabled = prefs[BEARER_TOKEN_ENABLED_KEY] ?: true,
        publicUrlOverride = prefs[PUBLIC_URL_OVERRIDE_KEY] ?: "",
        toolPermissionsConfig = readToolPermissions(prefs),
        privacyModeConfig = PrivacyModeConfig.fromJsonOrDefault(prefs[PRIVACY_MODE_CONFIG_KEY]),
        hideFromRecents = prefs[HIDE_FROM_RECENTS_KEY] ?: false,
        shellConfig = mapShellConfig(prefs),
        limits = readLimitsConfig(prefs),
    )

/** The one-time bearer-enabled migration, bearer-token auto-generation and tunnel migrations. */
private fun migrateAuthModel(prefs: MutablePreferences) {
    val existingInstall = isExistingInstall(prefs)
    // One-time bearer-enabled migration (idempotent; guarded).
    if (prefs[BEARER_TOKEN_ENABLED_INITIALIZED_KEY] != true) {
        val wasInitialized = prefs[BEARER_TOKEN_INITIALIZED_KEY] == true
        val hadToken = !prefs[BEARER_TOKEN_KEY].isNullOrEmpty()
        prefs[BEARER_TOKEN_ENABLED_KEY] = if (wasInitialized) hadToken else true
        prefs[BEARER_TOKEN_ENABLED_INITIALIZED_KEY] = true
    }
    // Bearer-token auto-generation: only when bearer is enabled and empty.
    if (prefs[BEARER_TOKEN_INITIALIZED_KEY] != true) {
        if (prefs[BEARER_TOKEN_ENABLED_KEY] == true && prefs[BEARER_TOKEN_KEY].isNullOrEmpty()) {
            prefs[BEARER_TOKEN_KEY] = generateTokenString()
        }
        prefs[BEARER_TOKEN_INITIALIZED_KEY] = true
    }
    migrateTunnelProvider(prefs)
    initTunnelLocalPort(prefs, existingInstall)
}

/**
 * Generates a random UUID string for use as a bearer token.
 */
private fun generateTokenString(): String = UUID.randomUUID().toString()

/**
 * One-time tunnel-provider migration: an install that ever wrote a tunnel setting without choosing a
 * provider was using the old default (Cloudflare) and keeps it; a fresh install (no tunnel key at all)
 * gets the new default, the free E2E tunnel.
 */
private fun migrateTunnelProvider(prefs: MutablePreferences) {
    if (prefs[TUNNEL_PROVIDER_MIGRATED_KEY] == true) return
    if (tunnelSettingKeys().any { prefs.contains(it) } && prefs[TUNNEL_PROVIDER_KEY] == null) {
        prefs[TUNNEL_PROVIDER_KEY] = TunnelProviderType.CLOUDFLARE.name
    }
    prefs[TUNNEL_PROVIDER_MIGRATED_KEY] = true
}

/** The tunnel settings other than the provider. */
private fun tunnelSettingKeys(): List<Preferences.Key<*>> =
    listOf(
        TUNNEL_ENABLED_KEY,
        NGROK_AUTHTOKEN_KEY,
        NGROK_DOMAIN_KEY,
        CLOUDFLARE_TUNNEL_MODE_KEY,
        CLOUDFLARE_TUNNEL_TOKEN_KEY,
        CLOUDFLARE_TUNNEL_EXTRA_ARGS_KEY,
        CLOUDFLARE_TUNNEL_RUN_ARGS_KEY,
    )

/**
 * Whether [prefs] were saved with HTTPS on and a Cloudflare/ngrok tunnel enabled on Localhost or Network: the tunnel
 * never ran, as it could not while the server served HTTPS. Read after [migrateTunnelProvider].
 */
private fun httpsKeptTunnelOff(prefs: Preferences): Boolean =
    prefs[HTTPS_ENABLED_KEY] == true &&
        prefs[TUNNEL_ENABLED_KEY] == true &&
        prefs[TUNNEL_PROVIDER_KEY] in setOf(TunnelProviderType.CLOUDFLARE.name, TunnelProviderType.NGROK.name) &&
        prefs[BINDING_ADDRESS_KEY] != BindingAddress.SPECIFIC.name

/**
 * Whether [prefs] were saved by an earlier run of the app: every first run since bearer tokens are generated marks
 * [BEARER_TOKEN_INITIALIZED_KEY], and a server port or tunnel setting is only saved by a user. MUST be read before
 * the first-run writes of [SettingsRepositoryImpl.ensureAuthModelMigrated].
 */
private fun isExistingInstall(prefs: Preferences): Boolean =
    prefs[BEARER_TOKEN_INITIALIZED_KEY] == true ||
        prefs.contains(PORT_KEY) ||
        prefs.contains(TUNNEL_PROVIDER_KEY) ||
        tunnelSettingKeys().any { prefs.contains(it) }

/**
 * One-time tunnel local port. An existing install keeps forwarding its Cloudflare/ngrok tunnel to the server port,
 * as it did so far (a Cloudflare named tunnel's dashboard points at it); a fresh install gets a random port, so that
 * a tunnel listener of its own never takes the server port. So does an existing install whose HTTPS kept its
 * tunnel off ([httpsKeptTunnelOff]): on the server port that tunnel would now keep the server from starting.
 */
private fun initTunnelLocalPort(
    prefs: MutablePreferences,
    existingInstall: Boolean,
) {
    if (prefs.contains(TUNNEL_LOCAL_PORT_KEY)) return
    prefs[TUNNEL_LOCAL_PORT_KEY] =
        if (existingInstall && !httpsKeptTunnelOff(prefs)) {
            prefs[PORT_KEY] ?: ServerConfig.DEFAULT_PORT
        } else {
            Random.nextInt(ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MIN, ServerConfig.TUNNEL_LOCAL_PORT_RANDOM_MAX + 1)
        }
}

private fun getBuiltinLocationPermissionsInternal(prefs: Preferences): Map<String, BuiltinPermissions> {
    val json = prefs[BUILTIN_LOCATION_PERMISSIONS_KEY] ?: return emptyMap()
    return parseBuiltinPermissionsJson(json)
}

/**
 * [SettingsRepository] implementation backed by Preferences DataStore.
 *
 * This is the single access point for all persisted settings in the
 * application. No other class should access DataStore directly.
 *
 * @property dataStore The Preferences DataStore instance provided by Hilt.
 */
@Suppress("TooManyFunctions")
class SettingsRepositoryImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val settingsChangeLogger: SettingsChangeLogger,
        eventChannelSettings: EventChannelSettings,
        arcTunnelSettings: ArcTunnelSettings,
        downloadSettings: DownloadSettings,
        shellSettings: ShellSettings,
        contactsSettings: ContactsSettings,
        starPromptSettings: StarPromptSettings,
    ) : SettingsRepository,
        EventChannelSettings by eventChannelSettings,
        ArcTunnelSettings by arcTunnelSettings,
        DownloadSettings by downloadSettings,
        ShellSettings by shellSettings,
        ContactsSettings by contactsSettings,
        StarPromptSettings by starPromptSettings {
        override val serverConfig: Flow<ServerConfig> =
            dataStore.data.map { prefs ->
                mapPreferencesToServerConfig(prefs)
            }

        override suspend fun getServerConfig(): ServerConfig {
            ensureAuthModelMigrated()
            return mapPreferencesToServerConfig(dataStore.data.first())
        }

        override suspend fun ensureAuthModelMigrated() {
            dataStore.edit { prefs -> migrateAuthModel(prefs) }
        }

        override suspend fun updateOauthEnabled(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[OAUTH_ENABLED_KEY] ?: true
                prefs[OAUTH_ENABLED_KEY] = enabled
                settingsChangeLogger.logToggle("oauth_enabled", old, enabled, R.string.log_subject_oauth)
            }
        }

        override suspend fun updateBearerTokenEnabled(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[BEARER_TOKEN_ENABLED_KEY] ?: true
                prefs[BEARER_TOKEN_ENABLED_KEY] = enabled
                settingsChangeLogger.logToggle(
                    "bearer_token_enabled",
                    old,
                    enabled,
                    R.string.log_subject_bearer_token_auth,
                )
                if (enabled && prefs[BEARER_TOKEN_KEY].isNullOrEmpty()) {
                    val generated = generateTokenString()
                    prefs[BEARER_TOKEN_KEY] = generated
                    val render = changedSecret(R.string.log_bearer_token_changed)
                    settingsChangeLogger.submit("bearer_token", "", generated, render)
                }
            }
        }

        override suspend fun updatePublicUrlOverride(url: String) =
            dataStore.logScalarChange(
                PUBLIC_URL_OVERRIDE_KEY,
                "public_url_override",
                url,
                "",
                settingsChangeLogger,
            ) { o, n ->
                uiText(R.string.log_public_url_override_changed, o.orNone(), n.orNone())
            }

        override fun validatePublicUrlOverride(url: String): Result<String> {
            if (url.isBlank()) {
                return Result.success("")
            }
            return try {
                val parsed = URL(url)
                if (parsed.protocol != "http" && parsed.protocol != "https") {
                    invalidSetting(URL_NOT_HTTP, "URL must use http or https protocol")
                } else {
                    Result.success(url)
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                val detail = "${e.message}"
                invalidSetting(URL_INVALID, "Invalid URL format: $detail", detail)
            }
        }

        override suspend fun getOrCreateJwtSigningSecret(): String {
            dataStore.data
                .first()[JWT_SIGNING_SECRET_KEY]
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
            dataStore.edit { prefs ->
                if (prefs[JWT_SIGNING_SECRET_KEY].isNullOrEmpty()) {
                    val raw = ByteArray(JWT_SECRET_BYTES).also { java.security.SecureRandom().nextBytes(it) }
                    prefs[JWT_SIGNING_SECRET_KEY] =
                        java.util.Base64
                            .getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(raw)
                }
            }
            // read-AFTER-edit: key is guaranteed present, so !! is always safe
            return dataStore.data.first()[JWT_SIGNING_SECRET_KEY]!!
        }

        override suspend fun updatePort(port: Int) =
            dataStore.logScalarChange(
                PORT_KEY,
                "port",
                port,
                ServerConfig.DEFAULT_PORT,
                settingsChangeLogger,
                changed(R.string.log_port_changed),
            )

        override suspend fun updateBindingAddress(bindingAddress: BindingAddress) =
            dataStore.logScalarChange(
                BINDING_ADDRESS_KEY,
                "binding_address",
                bindingAddress.name,
                BindingAddress.LOCALHOST.name,
                settingsChangeLogger,
                changed(R.string.log_binding_address_changed),
            )

        override suspend fun updateSpecificBindAddress(address: String) =
            dataStore.logScalarChange(
                SPECIFIC_BIND_ADDRESS_KEY,
                "specific_bind_address",
                address,
                "",
                settingsChangeLogger,
            ) { o, n ->
                uiText(R.string.log_specific_bind_address_changed, o, n)
            }

        override suspend fun updateTunnelLocalPort(port: Int) =
            dataStore.logScalarChange(
                TUNNEL_LOCAL_PORT_KEY,
                "tunnel_local_port",
                port,
                ServerConfig.DEFAULT_PORT,
                settingsChangeLogger,
            ) { o, n ->
                uiText(R.string.log_tunnel_local_port_changed, o, n)
            }

        override suspend fun updateBearerToken(token: String) =
            dataStore.logSecretChange(
                BEARER_TOKEN_KEY,
                "bearer_token",
                token,
                settingsChangeLogger,
                R.string.log_bearer_token_changed,
            )

        override suspend fun generateNewBearerToken(): String {
            val token = generateTokenString()
            updateBearerToken(token)
            return token
        }

        override suspend fun updateAutoStartOnBoot(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[AUTO_START_KEY] ?: false
                prefs[AUTO_START_KEY] = enabled
                settingsChangeLogger.logToggle("auto_start", old, enabled, R.string.log_subject_auto_start)
            }
        }

        override suspend fun updateAutoStopAfterInactivityMinutes(minutes: Int) =
            dataStore.storeAutoStopMinutes(minutes, settingsChangeLogger)

        override fun validateAutoStopAfterInactivityMinutes(minutes: Int): Result<Int> = validatedAutoStop(minutes)

        override suspend fun updateHideFromRecents(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[HIDE_FROM_RECENTS_KEY] ?: false
                prefs[HIDE_FROM_RECENTS_KEY] = enabled
                settingsChangeLogger.logToggle(
                    "hide_from_recents",
                    old,
                    enabled,
                    R.string.log_subject_hide_from_recents,
                )
            }
        }

        override suspend fun updateToolCallIndicatorEnabled(enabled: Boolean) =
            dataStore.storeToolCallIndicatorEnabled(enabled, settingsChangeLogger)

        override suspend fun updateToolCallIndicatorWaitSeconds(seconds: Int) {
            dataStore.storeIndicatorWait(seconds, settingsChangeLogger)
        }

        override suspend fun updateToolCallIndicatorWaitUnlimited(unlimited: Boolean) {
            dataStore.storeIndicatorWaitUnlimited(unlimited, settingsChangeLogger)
        }

        override fun validateToolCallIndicatorWaitSeconds(seconds: Int): Result<Int> = validatedIndicatorWait(seconds)

        override suspend fun updateLimit(
            limit: Limit,
            value: Int,
        ): Result<Int> = dataStore.updateLimitSetting(limit, value, settingsChangeLogger)

        override suspend fun updateLimitUnlimited(
            limit: Limit,
            unlimited: Boolean,
        ) = dataStore.storeLimitUnlimited(limit, unlimited, settingsChangeLogger)

        override fun validateLimit(
            limit: Limit,
            value: Int,
        ): Result<Int> = validatedLimit(limit, value)

        override val serverRunning: Flow<Boolean> =
            dataStore.data.map { prefs -> prefs[SERVER_RUNNING_KEY] ?: false }

        override suspend fun updateServerRunning(running: Boolean) {
            dataStore.edit { prefs -> prefs[SERVER_RUNNING_KEY] = running }
        }

        override suspend fun updateHttpsEnabled(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[HTTPS_ENABLED_KEY] ?: false
                prefs[HTTPS_ENABLED_KEY] = enabled
                settingsChangeLogger.logToggle("https_enabled", old, enabled, R.string.log_subject_https)
            }
        }

        override suspend fun updateCertificateSource(source: CertificateSource) =
            dataStore.logScalarChange(
                CERTIFICATE_SOURCE_KEY,
                "certificate_source",
                source.name,
                CertificateSource.AUTO_GENERATED.name,
                settingsChangeLogger,
                changed(R.string.log_certificate_source_changed),
            )

        override suspend fun updateCertificateHostname(hostname: String) =
            dataStore.logScalarChange(
                CERTIFICATE_HOSTNAME_KEY,
                "certificate_hostname",
                hostname,
                ServerConfig.DEFAULT_CERTIFICATE_HOSTNAME,
                settingsChangeLogger,
                changed(R.string.log_certificate_hostname_changed),
            )

        override suspend fun updateTunnelEnabled(enabled: Boolean) {
            dataStore.edit { prefs ->
                val old = prefs[TUNNEL_ENABLED_KEY] ?: false
                prefs[TUNNEL_ENABLED_KEY] = enabled
                if (enabled && !old) prefs.remove(REGISTER_CARD_DISMISSED_KEY)
                settingsChangeLogger.logToggle("tunnel_enabled", old, enabled, R.string.log_subject_tunnel)
            }
        }

        override suspend fun updateTunnelProvider(provider: TunnelProviderType) =
            dataStore.logScalarChange(
                TUNNEL_PROVIDER_KEY,
                "tunnel_provider",
                provider.name,
                TunnelProviderType.ARC_TUNNEL.name,
                settingsChangeLogger,
                changed(R.string.log_tunnel_provider_changed),
            )

        override suspend fun updateNgrokAuthtoken(authtoken: String) =
            dataStore.logSecretChange(
                NGROK_AUTHTOKEN_KEY,
                "ngrok_authtoken",
                authtoken,
                settingsChangeLogger,
                R.string.log_ngrok_authtoken_changed,
            )

        override suspend fun updateNgrokDomain(domain: String) =
            dataStore.logScalarChange(
                NGROK_DOMAIN_KEY,
                "ngrok_domain",
                domain,
                "",
                settingsChangeLogger,
                changed(R.string.log_ngrok_domain_changed),
            )

        override suspend fun updateCloudflareTunnelMode(mode: CloudflareTunnelMode) =
            dataStore.logScalarChange(
                CLOUDFLARE_TUNNEL_MODE_KEY,
                "cloudflare_tunnel_mode",
                mode.name,
                CloudflareTunnelMode.FREE.name,
                settingsChangeLogger,
                changed(R.string.log_cloudflare_tunnel_mode_changed),
            )

        override suspend fun updateCloudflareTunnelToken(token: String) =
            dataStore.logSecretChange(
                CLOUDFLARE_TUNNEL_TOKEN_KEY,
                "cloudflare_tunnel_token",
                token,
                settingsChangeLogger,
                R.string.log_cloudflare_tunnel_token_changed,
            )

        override suspend fun updateCloudflareTunnelExtraArgs(extraArgs: String) =
            dataStore.storeCloudflareExtraArgs(settingsChangeLogger, extraArgs)

        override suspend fun updateCloudflareTunnelRunArgs(runArgs: String) =
            dataStore.storeCloudflareRunArgs(settingsChangeLogger, runArgs)

        override suspend fun updateFileSizeLimit(limitMb: Int) {
            dataStore.storeFileSizeLimit(limitMb, settingsChangeLogger)
        }

        override fun validateFileSizeLimit(limitMb: Int): Result<Int> =
            if (limitMb >= ServerConfig.MIN_FILE_SIZE_LIMIT_MB) {
                Result.success(limitMb)
            } else {
                invalidSetting(
                    FILE_SIZE_LIMIT_OUT_OF_RANGE,
                    "File size limit must be at least ${ServerConfig.MIN_FILE_SIZE_LIMIT_MB} MB",
                    ServerConfig.MIN_FILE_SIZE_LIMIT_MB,
                )
            }

        override suspend fun updateFileSizeLimitUnlimited(unlimited: Boolean) {
            dataStore.storeFileSizeLimitUnlimited(unlimited, settingsChangeLogger)
        }

        override suspend fun updateDownloadTimeout(seconds: Int) {
            dataStore.storeDownloadTimeout(seconds, settingsChangeLogger)
        }

        override suspend fun updateDeviceSlug(slug: String) =
            dataStore.logScalarChange(
                DEVICE_SLUG_KEY,
                "device_slug",
                slug,
                "",
                settingsChangeLogger,
                changed(R.string.log_device_slug_changed),
            )

        override suspend fun updateToolPermissionsConfig(config: ToolPermissionsConfig) {
            dataStore.edit { prefs ->
                val old = readToolPermissions(prefs)
                writeToolPermissions(prefs, config)
                logToolPermissionsDiff(settingsChangeLogger, old, config)
            }
        }

        override suspend fun updateToolEnabled(
            toolName: String,
            enabled: Boolean,
        ) {
            dataStore.edit { prefs -> updateToolEnabledIn(prefs, toolName, enabled, settingsChangeLogger) }
        }

        override suspend fun updateParamEnabled(
            toolName: String,
            paramName: String,
            enabled: Boolean,
        ) {
            dataStore.edit { prefs -> updateParamEnabledIn(prefs, toolName, paramName, enabled, settingsChangeLogger) }
        }

        private suspend fun editPrivacyConfig(transform: (PrivacyModeConfig) -> PrivacyModeConfig) {
            dataStore.edit { prefs -> editPrivacyConfigIn(prefs, transform, settingsChangeLogger) }
        }

        override suspend fun updatePrivacyModeConfig(config: PrivacyModeConfig) = editPrivacyConfig { config }

        override suspend fun updatePrivacyModeEnabled(enabled: Boolean) {
            editPrivacyConfig { it.copy(enabled = enabled) }
        }

        override suspend fun updatePrivacyCategoryEnabled(
            category: PiiCategory,
            enabled: Boolean,
        ) = editPrivacyConfig {
            it.copy(
                disabledCategories =
                    if (enabled) it.disabledCategories - category else it.disabledCategories + category,
            )
        }

        override suspend fun updatePrivacyRedactionMode(mode: RedactionMode) {
            editPrivacyConfig { it.copy(redactionMode = mode) }
        }

        override suspend fun updatePrivacyPlaceholderFormat(format: PlaceholderFormat) =
            editPrivacyConfig { it.copy(placeholderFormat = format) }

        override suspend fun updatePrivacyBenchmarkEstimateSeconds(seconds: Double) {
            dataStore.edit { prefs -> prefs[PRIVACY_BENCHMARK_SECONDS_KEY] = seconds.toString() }
        }

        override val privacyBenchmarkEstimateSeconds: Flow<Double?> =
            dataStore.data.map { prefs -> prefs[PRIVACY_BENCHMARK_SECONDS_KEY]?.toDoubleOrNull() }

        override suspend fun updatePrivacyModeCardDismissed(dismissed: Boolean) {
            dataStore.edit { prefs -> prefs[PRIVACY_CARD_DISMISSED_KEY] = dismissed }
        }

        override val privacyModeCardDismissed: Flow<Boolean> =
            dataStore.data.map { prefs -> prefs[PRIVACY_CARD_DISMISSED_KEY] ?: false }

        override suspend fun updateRegisterCardDismissed(dismissed: Boolean) {
            dataStore.edit { prefs -> prefs[REGISTER_CARD_DISMISSED_KEY] = dismissed }
        }

        override val registerCardDismissed: Flow<Boolean> =
            dataStore.data.map { prefs -> prefs[REGISTER_CARD_DISMISSED_KEY] ?: false }

        override val autoUpdateCheckEnabled: Flow<Boolean> =
            dataStore.data.map { prefs -> prefs[AUTO_UPDATE_CHECK_ENABLED_KEY] ?: true }

        override suspend fun updateAutoUpdateCheckEnabled(enabled: Boolean) {
            dataStore.edit { prefs -> prefs[AUTO_UPDATE_CHECK_ENABLED_KEY] = enabled }
        }

        override val availableUpdate: Flow<AvailableUpdate?> =
            dataStore.data.map { prefs ->
                val version = prefs[AVAILABLE_UPDATE_VERSION_KEY]
                val url = prefs[AVAILABLE_UPDATE_URL_KEY]
                if (!version.isNullOrEmpty() && !url.isNullOrEmpty()) {
                    AvailableUpdate(version, url)
                } else {
                    null
                }
            }

        override suspend fun setAvailableUpdate(update: AvailableUpdate?) {
            if (update == null) {
                // Skip the write entirely when nothing is stored — avoids a redundant DataStore commit
                // (and a spurious dataStore.data emission) on every up-to-date check.
                val current = dataStore.data.first()
                if (!current.contains(AVAILABLE_UPDATE_VERSION_KEY) && !current.contains(AVAILABLE_UPDATE_URL_KEY)) {
                    return
                }
            }
            dataStore.edit { prefs ->
                if (update == null) {
                    prefs.remove(AVAILABLE_UPDATE_VERSION_KEY)
                    prefs.remove(AVAILABLE_UPDATE_URL_KEY)
                } else {
                    prefs[AVAILABLE_UPDATE_VERSION_KEY] = update.versionName
                    prefs[AVAILABLE_UPDATE_URL_KEY] = update.releaseUrl
                }
            }
        }

        override suspend fun getNotifiedUpdateVersion(): String {
            val prefs = dataStore.data.first()
            return prefs[NOTIFIED_UPDATE_VERSION_KEY] ?: ""
        }

        override suspend fun setNotifiedUpdateVersion(version: String) {
            dataStore.edit { prefs -> prefs[NOTIFIED_UPDATE_VERSION_KEY] = version }
        }

        override suspend fun getLastAutoCheckAtMillis(): Long {
            val prefs = dataStore.data.first()
            return prefs[LAST_AUTO_CHECK_AT_KEY] ?: 0L
        }

        override suspend fun setLastAutoCheckAtMillis(millis: Long) {
            dataStore.edit { prefs -> prefs[LAST_AUTO_CHECK_AT_KEY] = millis }
        }

        override fun validateDownloadTimeout(seconds: Int): Result<Int> =
            if (seconds >= ServerConfig.MIN_DOWNLOAD_TIMEOUT_SECONDS) {
                Result.success(seconds)
            } else {
                invalidSetting(
                    DOWNLOAD_TIMEOUT_OUT_OF_RANGE,
                    "Download timeout must be at least ${ServerConfig.MIN_DOWNLOAD_TIMEOUT_SECONDS} seconds",
                    ServerConfig.MIN_DOWNLOAD_TIMEOUT_SECONDS,
                )
            }

        override suspend fun updateDownloadTimeoutUnlimited(unlimited: Boolean) {
            dataStore.storeDownloadTimeoutUnlimited(unlimited, settingsChangeLogger)
        }

        @Suppress("ReturnCount")
        override fun validateDeviceSlug(slug: String): Result<String> {
            if (slug.length > ServerConfig.MAX_DEVICE_SLUG_LENGTH) {
                return invalidSetting(
                    DEVICE_SLUG_TOO_LONG,
                    "Device slug must be at most ${ServerConfig.MAX_DEVICE_SLUG_LENGTH} characters",
                    ServerConfig.MAX_DEVICE_SLUG_LENGTH,
                )
            }
            if (!ServerConfig.DEVICE_SLUG_PATTERN.matches(slug)) {
                val message = "Device slug can only contain letters, digits, and underscores"
                return invalidSetting(DEVICE_SLUG_INVALID, message)
            }
            return Result.success(slug)
        }

        override suspend fun getStoredLocations(): List<SettingsRepository.StoredLocation> {
            val prefs = dataStore.data.first()
            val jsonString = prefs[AUTHORIZED_LOCATIONS_KEY] ?: return emptyList()
            return parseStoredLocationsJson(jsonString)
        }

        override suspend fun addStoredLocation(location: SettingsRepository.StoredLocation) {
            dataStore.edit { prefs ->
                val existing = parseStoredLocationsJson(prefs[AUTHORIZED_LOCATIONS_KEY]).toMutableList()
                existing.add(location)
                prefs[AUTHORIZED_LOCATIONS_KEY] = serializeStoredLocationsJson(existing)
                settingsChangeLogger.submit("storage_add:${location.id}", "absent", "present") { _, _ ->
                    uiText(R.string.log_storage_location_added, location.description)
                }
            }
        }

        override suspend fun removeStoredLocation(locationId: String) {
            dataStore.edit { prefs ->
                val existing = parseStoredLocationsJson(prefs[AUTHORIZED_LOCATIONS_KEY]).toMutableList()
                val removed = existing.firstOrNull { it.id == locationId }
                existing.removeAll { it.id == locationId }
                prefs[AUTHORIZED_LOCATIONS_KEY] = serializeStoredLocationsJson(existing)
                if (removed != null) {
                    settingsChangeLogger.submit("storage_remove:$locationId", "present", "absent") { _, _ ->
                        uiText(R.string.log_storage_location_removed, removed.description)
                    }
                }
            }
        }

        override suspend fun updateLocationDescription(
            locationId: String,
            description: String,
        ) {
            dataStore.edit { prefs ->
                val existing = parseStoredLocationsJson(prefs[AUTHORIZED_LOCATIONS_KEY]).toMutableList()
                val index = existing.indexOfFirst { it.id == locationId }
                if (index >= 0) {
                    val oldDescription = existing[index].description
                    existing[index] = existing[index].copy(description = description)
                    prefs[AUTHORIZED_LOCATIONS_KEY] = serializeStoredLocationsJson(existing)
                    settingsChangeLogger.submit("storage_desc:$locationId", oldDescription, description) { o, n ->
                        uiText(R.string.log_storage_location_renamed, o, n)
                    }
                } else {
                    Log.w(TAG, "updateLocationDescription: location ${sanitizeLocationId(locationId)} not found, no-op")
                }
            }
        }

        override suspend fun updateLocationAllowWrite(
            locationId: String,
            allowWrite: Boolean,
        ) {
            dataStore.edit { prefs ->
                val existing = parseStoredLocationsJson(prefs[AUTHORIZED_LOCATIONS_KEY]).toMutableList()
                val index = existing.indexOfFirst { it.id == locationId }
                if (index >= 0) {
                    val description = existing[index].description
                    val old = existing[index].allowWrite
                    existing[index] = existing[index].copy(allowWrite = allowWrite)
                    prefs[AUTHORIZED_LOCATIONS_KEY] = serializeStoredLocationsJson(existing)
                    settingsChangeLogger.submit(
                        "storage_write:$locationId",
                        old.toString(),
                        allowWrite.toString(),
                    ) { _, n ->
                        storageAccessText(description, write = true, allowed = n.toBoolean())
                    }
                } else {
                    Log.w(TAG, "updateLocationAllowWrite: location ${sanitizeLocationId(locationId)} not found, no-op")
                }
            }
        }

        override suspend fun updateLocationAllowDelete(
            locationId: String,
            allowDelete: Boolean,
        ) {
            dataStore.edit { prefs ->
                val existing = parseStoredLocationsJson(prefs[AUTHORIZED_LOCATIONS_KEY]).toMutableList()
                val index = existing.indexOfFirst { it.id == locationId }
                if (index >= 0) {
                    val description = existing[index].description
                    val old = existing[index].allowDelete
                    existing[index] = existing[index].copy(allowDelete = allowDelete)
                    prefs[AUTHORIZED_LOCATIONS_KEY] = serializeStoredLocationsJson(existing)
                    settingsChangeLogger.submit(
                        "storage_delete:$locationId",
                        old.toString(),
                        allowDelete.toString(),
                    ) { _, n ->
                        storageAccessText(description, write = false, allowed = n.toBoolean())
                    }
                } else {
                    Log.w(TAG, "updateLocationAllowDelete: location ${sanitizeLocationId(locationId)} not found, no-op")
                }
            }
        }

        override suspend fun getBuiltinLocationPermissions(): Map<String, BuiltinPermissions> =
            getBuiltinLocationPermissionsInternal(dataStore.data.first())

        override suspend fun updateBuiltinLocationAllowWrite(
            locationId: String,
            allowWrite: Boolean,
        ) {
            dataStore.edit { prefs ->
                val current = getBuiltinLocationPermissionsInternal(prefs)
                val existing = current[locationId] ?: BuiltinPermissions()
                val updated = current + (locationId to existing.copy(allowWrite = allowWrite))
                prefs[BUILTIN_LOCATION_PERMISSIONS_KEY] = serializeBuiltinPermissions(updated)
                settingsChangeLogger.submit(
                    "storage_write:$locationId",
                    existing.allowWrite.toString(),
                    allowWrite.toString(),
                ) { _, n ->
                    storageAccessText(locationId, write = true, allowed = n.toBoolean())
                }
            }
        }

        override suspend fun updateBuiltinLocationAllowDelete(
            locationId: String,
            allowDelete: Boolean,
        ) {
            dataStore.edit { prefs ->
                val current = getBuiltinLocationPermissionsInternal(prefs)
                val existing = current[locationId] ?: BuiltinPermissions()
                val updated = current + (locationId to existing.copy(allowDelete = allowDelete))
                prefs[BUILTIN_LOCATION_PERMISSIONS_KEY] = serializeBuiltinPermissions(updated)
                settingsChangeLogger.submit(
                    "storage_delete:$locationId",
                    existing.allowDelete.toString(),
                    allowDelete.toString(),
                ) { _, n ->
                    storageAccessText(locationId, write = false, allowed = n.toBoolean())
                }
            }
        }

        override fun validatePort(port: Int): Result<Int> =
            if (port in ServerConfig.MIN_PORT..ServerConfig.MAX_PORT) {
                Result.success(port)
            } else {
                invalidSetting(
                    PORT_OUT_OF_RANGE,
                    "Port must be between ${ServerConfig.MIN_PORT} and ${ServerConfig.MAX_PORT}",
                    ServerConfig.MIN_PORT,
                    ServerConfig.MAX_PORT,
                )
            }

        @Suppress("ReturnCount")
        override fun validateCertificateHostname(hostname: String): Result<String> {
            if (hostname.isBlank()) {
                return invalidSetting(CERTIFICATE_HOSTNAME_EMPTY, "Certificate hostname must not be empty")
            }

            if (!HOSTNAME_PATTERN.matches(hostname)) {
                return invalidSetting(
                    CERTIFICATE_HOSTNAME_INVALID,
                    "Certificate hostname contains invalid characters. Use only letters, digits, hyphens, and dots.",
                )
            }

            return Result.success(hostname)
        }
    }
