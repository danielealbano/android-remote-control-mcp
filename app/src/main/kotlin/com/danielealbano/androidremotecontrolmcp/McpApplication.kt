package com.danielealbano.androidremotecontrolmcp

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.services.apps.AppIconCache
import com.danielealbano.androidremotecontrolmcp.services.shell.ShizukuProviderSwitchImpl
import com.danielealbano.androidremotecontrolmcp.services.tunnel.arctunnel.ArcTunnelServiceAlertsImpl
import com.danielealbano.androidremotecontrolmcp.services.update.UpdateCheckScheduler
import com.danielealbano.androidremotecontrolmcp.startup.runFlavorStartupMigrations
import com.danielealbano.androidremotecontrolmcp.utils.LanguageChangeCallback
import com.jakewharton.processphoenix.ProcessPhoenix
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import rikka.shizuku.ShizukuProvider
import javax.inject.Inject
import androidx.work.Configuration as WorkConfiguration

@HiltAndroidApp
class McpApplication :
    Application(),
    WorkConfiguration.Provider {
    @Inject
    lateinit var appIconCache: AppIconCache

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    // On-demand WorkManager initialization (the default initializer is removed in the manifest) so the
    // Hilt-provided worker factory is used for @HiltWorker construction. Built once (lazy): workerFactory
    // is injected in super.onCreate(), before schedulePeriodic() first touches WorkManager.
    override val workManagerConfiguration: WorkConfiguration by lazy {
        WorkConfiguration
            .Builder()
            .setWorkerFactory(workerFactory)
            .build()
    }

    override fun attachBaseContext(base: Context) {
        ShizukuProvider.disableAutomaticSuiInitialization()
        super.attachBaseContext(base)
        ShizukuProviderSwitchImpl.recordProcessStart(base)
    }

    override fun onCreate() {
        super.onCreate()
        if (ProcessPhoenix.isPhoenixProcess(this)) return
        // Flavor-specific one-time migrations (gms: geofence config → dedicated key), launched eagerly
        // on a background coroutine (non-blocking — must never stall onCreate). No-op in foss.
        runFlavorStartupMigrations(this)
        createNotificationChannels()
        ArcTunnelServiceAlertsImpl.clearLeftover(this)
        configureOsmdroid()
        appIconCache.preload()
        // Apply the one-time auth-model migration eagerly so the UI Flow reflects the migrated model
        // promptly at startup (idempotent; the server start path also guarantees it via getServerConfig()).
        CoroutineScope(Dispatchers.IO).launch {
            settingsRepository.ensureAuthModelMigrated()
            settingsRepository.syncShizukuProvider()
        }
        UpdateCheckScheduler.schedulePeriodic(this)
        Log.i(TAG, "Application initialized, notification channels created")
    }

    private fun configureOsmdroid() {
        val osmConfig = Configuration.getInstance()
        osmConfig.userAgentValue = packageName
        osmConfig.osmdroidBasePath = filesDir
        osmConfig.osmdroidTileCache = cacheDir.resolve("osmdroid")
    }

    // Android keeps channel names and descriptions in the language they were registered in
    private val channelLanguages = LanguageChangeCallback { createNotificationChannels() }

    private fun createNotificationChannels() {
        channelLanguages.register(this)
        val notificationManager = getSystemService(NotificationManager::class.java)

        val mcpServerChannel =
            NotificationChannel(
                MCP_SERVER_CHANNEL_ID,
                getString(R.string.notification_channel_mcp_server_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_mcp_server_description)
            }

        val oauthApprovalChannel =
            NotificationChannel(
                OAUTH_APPROVAL_CHANNEL_ID,
                getString(R.string.notification_channel_oauth_approval_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.notification_channel_oauth_approval_description)
            }

        val updateChannel =
            NotificationChannel(
                UPDATE_CHANNEL_ID,
                getString(R.string.notification_channel_update_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.notification_channel_update_description)
            }

        val arcTunnelAlertChannel =
            NotificationChannel(
                ARC_TUNNEL_ALERT_CHANNEL_ID,
                getString(R.string.notification_channel_arc_tunnel_alert_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.notification_channel_arc_tunnel_alert_description)
            }

        val elevationApprovalChannel =
            NotificationChannel(
                ELEVATION_APPROVAL_CHANNEL_ID,
                getString(R.string.notification_channel_elevation_approval_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.notification_channel_elevation_approval_description)
            }

        notificationManager.createNotificationChannel(mcpServerChannel)
        notificationManager.createNotificationChannel(oauthApprovalChannel)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                ARC_TUNNEL_STATUS_CHANNEL_ID,
                getString(R.string.notification_channel_arc_tunnel_status_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.notification_channel_arc_tunnel_status_description)
            },
        )
        notificationManager.createNotificationChannel(updateChannel)
        notificationManager.createNotificationChannel(arcTunnelAlertChannel)
        notificationManager.createNotificationChannel(elevationApprovalChannel)
    }

    companion object {
        private const val TAG = "MCP:Application"
        const val MCP_SERVER_CHANNEL_ID = "mcp_server_channel"
        const val OAUTH_APPROVAL_CHANNEL_ID = "oauth_approval_channel"
        const val UPDATE_CHANNEL_ID = "update_channel"
        const val ARC_TUNNEL_ALERT_CHANNEL_ID = "arc_tunnel_alert_channel"
        const val ARC_TUNNEL_STATUS_CHANNEL_ID = "arc_tunnel_status_channel"
        const val ELEVATION_APPROVAL_CHANNEL_ID = "shell_elevation_approval_channel"
    }
}
