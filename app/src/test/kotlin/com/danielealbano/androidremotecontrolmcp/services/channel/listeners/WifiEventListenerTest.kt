// Note: the connection events are tested through the network callback the listener registers on a mocked
// ConnectivityManager, fed with mocked NetworkCapabilities and WifiInfo, and the FLAG_INCLUDE_LOCATION_INFO flag
// through the flags the WifiNetworkCallback passes to Android.
package com.danielealbano.androidremotecontrolmcp.services.channel.listeners

import android.content.Context
import android.net.ConnectivityManager
import android.net.ConnectivityManager.NetworkCallback
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelConnectionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.ChannelEvent
import com.danielealbano.androidremotecontrolmcp.data.model.WifiChannelConfig
import com.danielealbano.androidremotecontrolmcp.services.channel.EventDispatcher
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("WifiEventListener")
class WifiEventListenerTest {
    private fun createMockDispatcher(): EventDispatcher {
        val mock = mockk<EventDispatcher>(relaxed = true)
        coEvery { mock.dispatch(any()) } returns Result.success(Unit)
        coEvery { mock.connectionStatus } returns
            MutableStateFlow(ChannelConnectionStatus.Idle)
        return mock
    }

    @Nested
    @DisplayName("lifecycle")
    inner class Lifecycle {
        private val handler = mockk<Handler>(relaxed = true)

        private fun idleListener() = WifiEventListener(createMockDispatcher(), mockk(relaxed = true), mockk(), handler)

        @Test
        fun `updateConfig stores new config without crash`() {
            val listener = idleListener()
            val config =
                WifiChannelConfig(
                    enabled = true,
                    ssids = setOf("TestWiFi"),
                    notifyOnDiscovered = false,
                )
            listener.updateConfig(config)
            // @Volatile config stored — no crash means thread-safe write succeeded
        }

        @Test
        fun `stop is safe to call without start`() {
            val listener = idleListener()
            listener.stop()
            // Should not throw — safe to call without start
        }

        @Test
        fun `stop is idempotent`() {
            val listener = idleListener()
            listener.stop()
            listener.stop()
            // Double stop should be safe
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Nested
    @DisplayName("connection events")
    inner class ConnectionEvents {
        private val connectivity = mockk<ConnectivityManager>(relaxed = true)
        private val request = mockk<NetworkRequest>()
        private val context =
            mockk<Context>(relaxed = true).also { context ->
                every { context.applicationContext } returns context
                every { context.getSystemService(WifiManager::class.java) } returns mockk(relaxed = true)
                every { context.getSystemService(ConnectivityManager::class.java) } returns connectivity
            }
        private val callbacks = mutableListOf<NetworkCallback>()
        private val events = mutableListOf<ChannelEvent>()
        private val dispatcher =
            mockk<EventDispatcher>().also { dispatcher ->
                coEvery { dispatcher.dispatch(capture(events)) } returns Result.success(Unit)
            }
        private val scope = CoroutineScope(UnconfinedTestDispatcher())
        private val handler = mockk<Handler>(relaxed = true)
        private val goneChecks = mutableListOf<Runnable>()
        private val listener = WifiEventListener(dispatcher, scope, request, handler)
        private val first = mockk<Network>()
        private val second = mockk<Network>()

        // The network of first as a later callback receives it: Android gives each callback its own Network object,
        // equal by netId
        private val firstAgain = mockk<Network>()

        init {
            every { connectivity.registerNetworkCallback(request, capture(callbacks), handler) } returns Unit
            every { connectivity.getNetworkCapabilities(any()) } returns mockk()
            every { handler.postDelayed(capture(goneChecks), any()) } returns true
            every { first.hashCode() } returns FIRST_NET_ID
            every { firstAgain.hashCode() } returns FIRST_NET_ID
            every { first == firstAgain } returns true
            every { firstAgain == first } returns true
        }

        @AfterEach
        fun cancelScope() {
            scope.cancel()
        }

        private fun start(config: WifiChannelConfig = WifiChannelConfig(enabled = true, ssids = setOf(HOME, OFFICE))) =
            listener.start(config, context)

        private fun wifi(
            name: String,
            accessPoint: String = HOME_BSSID,
        ): NetworkCapabilities {
            val info =
                mockk<WifiInfo> {
                    every { ssid } returns name
                    every { bssid } returns accessPoint
                }
            return mockk { every { transportInfo } returns info }
        }

        private fun listed(
            name: String,
            accessPoint: String = HOME_BSSID,
        ) = wifi("\"$name\"", accessPoint)

        private fun hidden() = wifi(WifiManager.UNKNOWN_SSID, HIDDEN_BSSID)

        private fun sent(): List<String> =
            events.map { event ->
                val data = event.data.jsonObject
                listOf(
                    event.type,
                    data.getValue("eventType").jsonPrimitive.content,
                    data.getValue("ssid").jsonPrimitive.content,
                    data.getValue("bssid").jsonPrimitive.contentOrNull,
                ).joinToString(" ")
            }

        @Test
        fun `start registers one network callback for the WiFi request, on the handler, with location info`() {
            start()

            verify(exactly = 1) { connectivity.registerNetworkCallback(request, any<NetworkCallback>(), handler) }
            assertEquals(1, callbacks.size)
            assertEquals(NetworkCallback.FLAG_INCLUDE_LOCATION_INFO, (callbacks.single() as WifiNetworkCallback).flags)
        }

        @Test
        fun `the listed network Android reports after the registration is sent as connected`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `further capability updates of the same network send nothing more`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            callbacks.single().onCapabilitiesChanged(first, listed(HOME))

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `losing the reported network sends disconnected without a BSSID`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            callbacks.single().onLost(first)

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
        }

        @Test
        fun `a network that is not listed sends nothing, connected or lost`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed("Cafe"))
            callbacks.single().onLost(first)

            assertTrue(sent().isEmpty())
        }

        @Test
        fun `capabilities without WiFi information send nothing`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, mockk { every { transportInfo } returns null })
            callbacks.single().onLost(first)

            assertTrue(sent().isEmpty())
        }

        @Test
        fun `a hidden SSID sends nothing, connected or lost`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, hidden())
            callbacks.single().onLost(first)

            assertTrue(sent().isEmpty())
        }

        @Test
        fun `an SSID hidden after the connection keeps the network connected until it is lost`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            callbacks.single().onCapabilitiesChanged(first, hidden())
            callbacks.single().onLost(first)

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
        }

        @Test
        fun `a listed network named like the hidden SSID is still reported, as Android quotes a real SSID`() {
            start(WifiChannelConfig(enabled = true, ssids = setOf(WifiManager.UNKNOWN_SSID)))

            callbacks.single().onCapabilitiesChanged(first, listed(WifiManager.UNKNOWN_SSID))

            assertEquals(listOf("wifi connected ${WifiManager.UNKNOWN_SSID} $HOME_BSSID"), sent())
        }

        @Test
        fun `switching between two listed networks sends connected for the new and disconnected for the old`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            callbacks.single().onCapabilitiesChanged(second, listed(OFFICE, OFFICE_BSSID))
            callbacks.single().onLost(first)

            assertEquals(
                listOf(
                    "wifi connected $HOME $HOME_BSSID",
                    "wifi connected $OFFICE $OFFICE_BSSID",
                    "wifi disconnected $HOME null",
                ),
                sent(),
            )
        }

        @Test
        fun `switching between two networks of the same SSID sends nothing until the last one is lost`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            callbacks.single().onCapabilitiesChanged(second, listed(HOME, OFFICE_BSSID))
            callbacks.single().onLost(first)
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())

            callbacks.single().onLost(second)
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
        }

        @Test
        fun `connected and disconnected are not sent with their toggles off`() {
            start(
                WifiChannelConfig(
                    enabled = true,
                    ssids = setOf(HOME),
                    notifyOnConnected = false,
                    notifyOnDisconnected = false,
                ),
            )

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            callbacks.single().onLost(first)

            assertTrue(sent().isEmpty())
        }

        @Test
        fun `a network removed from the list while connected sends no disconnected`() {
            start()

            callbacks.single().onCapabilitiesChanged(first, listed(HOME))
            listener.updateConfig(WifiChannelConfig(enabled = true, ssids = setOf(OFFICE)))
            callbacks.single().onLost(first)

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `refreshConnectionState registers the new callback before unregistering the previous one`() {
            start()

            listener.refreshConnectionState()

            assertEquals(2, callbacks.size)
            assertNotSame(callbacks[0], callbacks[1])
            assertEquals(NetworkCallback.FLAG_INCLUDE_LOCATION_INFO, (callbacks[1] as WifiNetworkCallback).flags)
            verifyOrder {
                connectivity.registerNetworkCallback(request, callbacks[0], handler)
                connectivity.registerNetworkCallback(request, callbacks[1], handler)
                connectivity.unregisterNetworkCallback(callbacks[0])
            }
            verify(exactly = 0) { connectivity.unregisterNetworkCallback(callbacks[1]) }
        }

        @Test
        fun `refreshConnectionState reports a network whose SSID was hidden as connected`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, hidden())

            listener.refreshConnectionState()
            callbacks[1].onCapabilitiesChanged(firstAgain, listed(HOME))

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `refreshConnectionState does not report a network still connected again, and its later loss once`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))

            listener.refreshConnectionState()
            callbacks[1].onCapabilitiesChanged(firstAgain, listed(HOME))
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())

            callbacks[1].onLost(firstAgain)
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
        }

        @Test
        fun `refreshConnectionState sends disconnected for a reported network Android no longer knows, once`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))
            // Lost while its loss was still queued for the previous callback, which Android drops with it
            every { connectivity.getNetworkCapabilities(first) } returns null

            listener.refreshConnectionState()
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())

            // A loss between the two registrations also reaches the new callback
            callbacks[1].onLost(firstAgain)
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
        }

        @Test
        fun `refreshConnectionState checks again later for a loss Android had not processed yet`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))

            listener.refreshConnectionState()
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
            verify(exactly = 1) {
                handler.postDelayed(goneChecks.single(), WifiEventListener.GONE_NETWORK_CHECK_INTERVAL_MS)
            }

            // Android then processed the loss, delivered only to the unregistered callback
            every { connectivity.getNetworkCapabilities(first) } returns null
            goneChecks.single().run()

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
            // Nothing is counted any more: no further check
            assertEquals(1, goneChecks.size)
        }

        @Test
        fun `the check repeats while Android has not reported to the new callback and a network is counted`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))
            listener.refreshConnectionState()

            // Android has not processed the loss yet
            goneChecks[0].run()
            assertEquals(2, goneChecks.size)
            assertSame(goneChecks[0], goneChecks[1])
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())

            every { connectivity.getNetworkCapabilities(first) } returns null
            goneChecks[1].run()

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi disconnected $HOME null"), sent())
            assertEquals(2, goneChecks.size)
        }

        @Test
        fun `a later refresh replaces the pending check, and stop cancels it`() {
            start()

            listener.refreshConnectionState()
            listener.refreshConnectionState()
            listener.stop()

            assertEquals(2, goneChecks.size)
            assertSame(goneChecks[0], goneChecks[1])
            verifyOrder {
                handler.removeCallbacks(goneChecks[0])
                handler.postDelayed(goneChecks[0], WifiEventListener.GONE_NETWORK_CHECK_INTERVAL_MS)
                handler.removeCallbacks(goneChecks[0])
                handler.postDelayed(goneChecks[0], WifiEventListener.GONE_NETWORK_CHECK_INTERVAL_MS)
                handler.removeCallbacks(goneChecks[0])
            }
        }

        @Test
        fun `the first report of the new callback sends a dropped loss first, and ends the checks`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))
            listener.refreshConnectionState()
            // Android processed the loss, delivered only to the unregistered callback, then registered the new one
            every { connectivity.getNetworkCapabilities(first) } returns null

            callbacks[1].onCapabilitiesChanged(second, listed(HOME, OFFICE_BSSID))

            assertEquals(
                listOf(
                    "wifi connected $HOME $HOME_BSSID",
                    "wifi disconnected $HOME null",
                    "wifi connected $HOME $OFFICE_BSSID",
                ),
                sent(),
            )
            verify(exactly = 2) { handler.removeCallbacks(goneChecks.single()) }
            // A check already running does not post another one
            goneChecks.single().run()
            assertEquals(1, goneChecks.size)
        }

        @Test
        fun `the first report of the new callback for a hidden SSID also ends the checks`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))
            listener.refreshConnectionState()

            callbacks[1].onCapabilitiesChanged(firstAgain, hidden())
            goneChecks.single().run()

            assertEquals(1, goneChecks.size)
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `without a refresh a new network of a counted SSID does not check the other network`() {
            start()
            callbacks.single().onCapabilitiesChanged(first, listed(HOME))

            callbacks.single().onCapabilitiesChanged(second, listed(HOME, OFFICE_BSSID))

            verify(exactly = 0) { connectivity.getNetworkCapabilities(any()) }
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `refreshConnectionState keeps an SSID connected while another of its networks is still connected`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))
            callbacks[0].onCapabilitiesChanged(second, listed(HOME, OFFICE_BSSID))
            every { connectivity.getNetworkCapabilities(first) } returns null

            listener.refreshConnectionState()

            assertEquals(listOf("wifi connected $HOME $HOME_BSSID"), sent())
        }

        @Test
        fun `refreshConnectionState does nothing before start and after stop`() {
            listener.refreshConnectionState()
            verify(exactly = 0) { connectivity.registerNetworkCallback(any(), any<NetworkCallback>(), any()) }

            start()
            listener.stop()
            listener.refreshConnectionState()

            verify(exactly = 1) { connectivity.registerNetworkCallback(any(), any<NetworkCallback>(), any()) }
        }

        @Test
        fun `stop unregisters the current callback and forgets the connected networks`() {
            start()
            callbacks[0].onCapabilitiesChanged(first, listed(HOME))
            listener.refreshConnectionState()

            listener.stop()

            verify(exactly = 1) { connectivity.unregisterNetworkCallback(callbacks[0]) }
            verify(exactly = 1) { connectivity.unregisterNetworkCallback(callbacks[1]) }
            start()
            callbacks[2].onCapabilitiesChanged(first, listed(HOME))
            assertEquals(listOf("wifi connected $HOME $HOME_BSSID", "wifi connected $HOME $HOME_BSSID"), sent())
        }
    }

    @Nested
    @DisplayName("SSID matching")
    inner class SsidMatching {
        @Test
        fun `non-matching SSID is not in configured set`() {
            val config = WifiChannelConfig(enabled = true, ssids = setOf("MyNetwork"))
            assertFalse("OtherNetwork" in config.ssids)
        }

        @Test
        fun `matching SSID is in configured set`() {
            val config = WifiChannelConfig(enabled = true, ssids = setOf("MyNetwork"))
            assertTrue("MyNetwork" in config.ssids)
        }

        @Test
        fun `empty SSID set matches nothing`() {
            val config = WifiChannelConfig(enabled = true, ssids = emptySet())
            assertFalse("AnyNetwork" in config.ssids)
        }
    }

    @Nested
    @DisplayName("event type toggles")
    inner class EventTypeToggles {
        @Test
        fun `config with notifyOnDiscovered false disables discovery events`() {
            val config =
                WifiChannelConfig(
                    enabled = true,
                    ssids = setOf("MyNetwork"),
                    notifyOnDiscovered = false,
                    notifyOnLost = true,
                )
            assertFalse(config.notifyOnDiscovered)
            assertTrue(config.notifyOnLost)
        }

        @Test
        fun `config with all toggles disabled`() {
            val config =
                WifiChannelConfig(
                    enabled = true,
                    ssids = setOf("MyNetwork"),
                    notifyOnDiscovered = false,
                    notifyOnLost = false,
                    notifyOnConnected = false,
                    notifyOnDisconnected = false,
                )
            assertFalse(config.notifyOnDiscovered)
            assertFalse(config.notifyOnLost)
            assertFalse(config.notifyOnConnected)
            assertFalse(config.notifyOnDisconnected)
        }

        @Test
        fun `default config has all toggles enabled`() {
            val config = WifiChannelConfig(enabled = true, ssids = setOf("Net"))
            assertTrue(config.notifyOnDiscovered)
            assertTrue(config.notifyOnLost)
            assertTrue(config.notifyOnConnected)
            assertTrue(config.notifyOnDisconnected)
        }
    }

    @Nested
    @DisplayName("scan interval")
    inner class ScanInterval {
        @Test
        fun `scan interval constant is 2 minutes`() {
            // The SCAN_INTERVAL_MS constant should be 120_000L (2 minutes)
            // Verify via reflection or document that it matches Android throttling guidance
            assertEquals(
                120_000L,
                WifiEventListener::class.java
                    .getDeclaredField("SCAN_INTERVAL_MS")
                    .apply { isAccessible = true }
                    .get(null) as Long,
            )
        }
    }

    private companion object {
        const val HOME = "Home"
        const val OFFICE = "Office"
        const val HOME_BSSID = "02:11:22:33:44:55"
        const val OFFICE_BSSID = "02:66:77:88:99:aa"
        const val HIDDEN_BSSID = "02:00:00:00:00:00"
        const val FIRST_NET_ID = 100
    }
}
