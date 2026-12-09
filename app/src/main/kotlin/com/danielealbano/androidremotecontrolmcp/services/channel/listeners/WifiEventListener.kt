package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEventFactory
import com.danielealbano.androidremotecontrolmcp.data.model.WifiChannelConfig
import com.danielealbano.androidremotecontrolmcp.services.channel.EventDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * The WiFi event source. [start], [stop], [updateConfig] and [refreshConnectionState] are called on the main thread,
 * and the network callbacks run on [callbackHandler], the main looper by default, so the connection state is only ever
 * touched by one thread.
 */
class WifiEventListener(
    private val eventDispatcher: EventDispatcher,
    private val scope: CoroutineScope,
    private val networkRequest: NetworkRequest =
        NetworkRequest
            .Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build(),
    private val callbackHandler: Handler = Handler(Looper.getMainLooper()),
) {
    @Volatile
    private var currentConfig: WifiChannelConfig = WifiChannelConfig()
    private val previouslySeen: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // The WiFi networks counted as connected, each with its SSID, which was listed when the network was counted and may
    // have left the list since. A phone can be on two networks at once while it switches, and an SSID stays connected
    // while any of its networks is here.
    private val connectedNetworks = mutableMapOf<Network, String>()

    private var appContext: Context? = null
    private var scanReceiver: BroadcastReceiver? = null
    private var networkCallback: WifiNetworkCallback? = null

    // True from a refresh until the new callback reports for the first time, which proves Android registered it
    private var awaitingRegistration = false

    // Repeats while Android has not shown it registered the new callback and networks are still counted. A counted
    // network that still exists is reported to the new callback once Android registers it, so the checks end then.
    private val goneNetworkCheck =
        object : Runnable {
            override fun run() {
                reportGoneNetworks()
                if (awaitingRegistration && connectedNetworks.isNotEmpty()) {
                    callbackHandler.postDelayed(this, GONE_NETWORK_CHECK_INTERVAL_MS)
                }
            }
        }

    private var scanJob: Job? = null
    private var wifiManager: WifiManager? = null
    private var connectivityManager: ConnectivityManager? = null

    fun start(
        config: WifiChannelConfig,
        context: Context,
    ) {
        currentConfig = config
        appContext = context.applicationContext
        wifiManager = context.getSystemService(WifiManager::class.java)
        connectivityManager = context.getSystemService(ConnectivityManager::class.java)

        // Scan-based events (discovered/lost)
        scanReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    ctx: Context,
                    intent: Intent,
                ) {
                    handleScanResults()
                }
            }
        appContext!!.registerReceiver(
            scanReceiver,
            IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
        )

        // Connection-based events: Android reports the WiFi networks already connected right after the registration,
        // so a listed one is reported as connected when the listener starts
        networkCallback =
            createNetworkCallback().also { callback ->
                connectivityManager?.registerNetworkCallback(networkRequest, callback, callbackHandler)
            }

        // Periodic scan trigger (throttled by Android: ~4/2min foreground, ~1/30min background)
        // WifiManager.startScan() is deprecated since API 28 but there is NO non-deprecated
        // replacement for triggering WiFi scans. Android provides no successor API — apps must
        // either use startScan() or rely solely on passive scan results from the system.
        // This @Suppress is genuinely unavoidable per CLAUDE.md linting suppression rules.
        // Scan-based events are best-effort; connection events are real-time and not deprecated.
        scanJob =
            scope.launch {
                while (isActive) {
                    @Suppress("DEPRECATION")
                    wifiManager?.startScan()
                    delay(SCAN_INTERVAL_MS)
                }
            }
    }

    /**
     * Has Android report the connected WiFi networks again, so one whose SSID it hid (no location access yet) is
     * reported as connected now, while one already reported is not reported twice. Registers a new network callback
     * before unregistering the previous one. A loss Android had not delivered yet reaches only the previous callback
     * and is dropped with it, and the new one never hears of a network already gone when Android registers it, which it
     * does later and without telling, so a counted network Android no longer knows is reported as lost now, at the
     * first report of the new callback, and every [GONE_NETWORK_CHECK_INTERVAL_MS] until then. Does nothing before
     * [start] or after [stop].
     */
    fun refreshConnectionState() {
        val manager = connectivityManager ?: return
        val previous = networkCallback ?: return
        val callback = createNetworkCallback()
        manager.registerNetworkCallback(networkRequest, callback, callbackHandler)
        networkCallback = callback
        manager.unregisterNetworkCallback(previous)
        reportGoneNetworks()
        awaitingRegistration = true
        callbackHandler.removeCallbacks(goneNetworkCheck)
        callbackHandler.postDelayed(goneNetworkCheck, GONE_NETWORK_CHECK_INTERVAL_MS)
    }

    fun stop() {
        awaitingRegistration = false
        callbackHandler.removeCallbacks(goneNetworkCheck)
        scanJob?.cancel()
        scanJob = null
        scanReceiver?.let { receiver -> appContext?.unregisterReceiver(receiver) }
        networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        scanReceiver = null
        networkCallback = null
        appContext = null
        previouslySeen.clear()
        connectedNetworks.clear()
    }

    fun updateConfig(config: WifiChannelConfig) {
        currentConfig = config
    }

    // Without FLAG_INCLUDE_LOCATION_INFO, Android 12 and later always hide the SSID and the BSSID from the callback
    private fun createNetworkCallback(): WifiNetworkCallback =
        WifiNetworkCallback(
            ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO,
            ::handleCapabilitiesChanged,
            ::handleLost,
        )

    private fun handleCapabilitiesChanged(
        network: Network,
        caps: NetworkCapabilities,
    ) {
        // Any network, listed, hidden or not, is reported to a new callback, and only a new callback still reports
        // after a refresh, as Android drops what was queued for the previous one
        if (awaitingRegistration) {
            awaitingRegistration = false
            callbackHandler.removeCallbacks(goneNetworkCheck)
            reportGoneNetworks()
        }
        val wifiInfo = caps.transportInfo as? WifiInfo ?: return
        val cfg = currentConfig
        // A hidden SSID leaves the network as it was: onLost still ends it
        val ssid = listedSsid(wifiInfo, cfg) ?: return
        // Once per SSID: not again for a known network, nor while another network of the SSID is connected
        val newlyConnected =
            connectedNetworks.put(network, ssid) != ssid && connectedNetworks.values.count { it == ssid } == 1
        if (newlyConnected && cfg.notifyOnConnected) {
            scope.launch {
                eventDispatcher.dispatch(ChannelEventFactory.wifi(ssid, "connected", wifiInfo.bssid))
            }
        }
    }

    // Reports as lost every counted network Android no longer knows
    private fun reportGoneNetworks() {
        val manager = connectivityManager ?: return
        connectedNetworks.keys
            .filter { network -> manager.getNetworkCapabilities(network) == null }
            .forEach(::handleLost)
    }

    // The SSID of the network when it is listed, null when it is not or Android hides it (no location access). The
    // hidden value comes without quotes, so it is checked before they are removed: a network named "<unknown ssid>"
    // comes quoted.
    private fun listedSsid(
        wifiInfo: WifiInfo,
        cfg: WifiChannelConfig,
    ): String? =
        wifiInfo.ssid
            ?.takeIf { ssid -> ssid != WifiManager.UNKNOWN_SSID }
            ?.removeSurrounding("\"")
            ?.takeIf { ssid -> ssid in cfg.ssids }

    private fun handleLost(network: Network) {
        val ssid = connectedNetworks.remove(network) ?: return
        if (connectedNetworks.containsValue(ssid)) return
        val cfg = currentConfig
        if (ssid in cfg.ssids && cfg.notifyOnDisconnected) {
            scope.launch {
                eventDispatcher.dispatch(ChannelEventFactory.wifi(ssid, "disconnected", null))
            }
        }
    }

    @Suppress("DEPRECATION") // ScanResult.SSID deprecated API 33; getWifiSsid() returns WifiSsid
    // object not directly comparable to String. No non-deprecated String SSID accessor exists.
    private fun handleScanResults() {
        val cfg = currentConfig
        val results =
            try {
                wifiManager?.scanResults ?: return
            } catch (e: SecurityException) {
                // ACCESS_FINE_LOCATION / NEARBY_WIFI_DEVICES may have been revoked at runtime.
                android.util.Log.w(TAG, "Wi-Fi scan results unavailable (permission denied)", e)
                return
            }
        val currentSsids =
            results
                .mapNotNull { it.SSID }
                .filter { it in cfg.ssids }
                .toSet()

        // Discovered
        if (cfg.notifyOnDiscovered) {
            for (ssid in currentSsids - previouslySeen) {
                val bssid = results.firstOrNull { it.SSID == ssid }?.BSSID
                scope.launch {
                    eventDispatcher.dispatch(ChannelEventFactory.wifi(ssid, "discovered", bssid))
                }
            }
        }

        // Lost
        if (cfg.notifyOnLost) {
            for (ssid in previouslySeen - currentSsids) {
                scope.launch {
                    eventDispatcher.dispatch(ChannelEventFactory.wifi(ssid, "lost", null))
                }
            }
        }

        previouslySeen.clear()
        previouslySeen.addAll(currentSsids)
    }

    companion object {
        private const val TAG = "MCP:WifiEventListener"
        private const val SCAN_INTERVAL_MS = 120_000L // 2 minutes

        // How often the counted networks are checked after a refresh, until the new callback first reports
        internal const val GONE_NETWORK_CHECK_INTERVAL_MS = 3_000L
    }
}

/** The network callback of [WifiEventListener], keeping the [flags] it gives Android readable for the tests. */
internal class WifiNetworkCallback(
    val flags: Int,
    private val capabilitiesChanged: (Network, NetworkCapabilities) -> Unit,
    private val lost: (Network) -> Unit,
) : ConnectivityManager.NetworkCallback(flags) {
    override fun onCapabilitiesChanged(
        network: Network,
        networkCapabilities: NetworkCapabilities,
    ) = capabilitiesChanged(network, networkCapabilities)

    override fun onLost(network: Network) = lost(network)
}
