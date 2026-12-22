package com.shilapi.xcertplay.orchestration

import android.content.Context
import com.shilapi.xcertplay.airplay.*
import com.shilapi.xcertplay.network.*
import com.shilapi.xcertplay.transport.Iap2IdentificationConfig
import com.shilapi.xcertplay.transport.Iap2WirelessSecurity
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Which address family the next wireless attempt publishes (#1392, #1408). As on a car, each attempt is a new
 * controller, so between two attempts there is only what was saved.
 *
 * Adapted from upstream: kiaplay has no TestIphone/AirPlay-service harness here, so a "session" is a
 * loopback socket of the family it connects over handed to the controller's remember step, and a
 * missing event connection is delivered to the wireless listener's handler directly. The session-side
 * producer of that callback (control-thread report after the iPhone waited in vain) is not wired yet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class WirelessAddressFamilyTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("diplay_wireless", Context.MODE_PRIVATE)
    private val ipv4 = InetAddress.getByName("192.168.43.1")
    private val ipv6: InetAddress = Inet6Address.getByAddress(null, InetAddress.getByName("fe80::1234").address, 7)
    private val logs = CopyOnWriteArrayList<String>()
    private val airPlayConfig = AirPlayConfig("test", "02:00:00:00:00:02", "02:00:00:00:00:01", "1.0",
        AirPlayDisplayConfig(800, 480), port = 0)

    @Before fun setUp() { prefs.edit().clear().commit() }

    @Test fun withNothingProvenEveryFirstTcpTimeoutChangesTheFamily() {
        val published = List(4) { attempt { firstTcpTimeout() } }
        assertEquals(listOf("IPv4", "IPv6", "IPv4", "IPv6"), published)
        assertEquals(listOf("IPv4 next=IPv6", "IPv6 next=IPv4", "IPv4 next=IPv6", "IPv6 next=IPv4"),
            logs.filter { it.startsWith("wireless address family flip ") }
                .map { it.substringAfter("published=").substringBefore(" cause=") })
    }

    // #1392: IPv4 carries every session of this car, yet each timeout cost it a 30 s IPv6 attempt.
    @Test fun aFamilyThatCarriedASessionKeepsItsPlaceAfterOneTimeout() {
        attempt { session(IPV4_PEER) }
        assertEquals(listOf("IPv4", "IPv4", "IPv6", "IPv4"), List(4) { attempt { firstTcpTimeout() } })
        assertTrue(logs.toString(), logs.contains("wireless address family kept published=IPv4 next=IPv4 " +
            "cause=no_tcp proven=IPv4 earlierFailures=0"))
    }

    @Test fun aSessionBetweenTwoTimeoutsStartsTheCountAgain() {
        attempt { session(IPV4_PEER) }
        val published = List(3) {
            attempt { firstTcpTimeout() }
            attempt { session(IPV4_PEER) }
        }
        assertEquals(listOf("IPv4", "IPv4", "IPv4"), published)
    }

    // #1408: the firewall lets port 7000 through on IPv4 and drops the event port; IPv6 is not filtered.
    @Test fun aMissingEventConnectionMovesToTheOtherFamilyWhichThenStays() {
        assertEquals("IPv4", attempt { missingEventConnection(IPV4_PEER) })
        assertTrue(logs.toString(), logs.contains("wireless address family flip published=IPv4 next=IPv6 " +
            "cause=no_event_connection proven=none earlierFailures=0"))
        assertEquals("IPv6", attempt { session(IPV6_PEER) })
        assertTrue(logs.toString(), logs.contains("wireless address family proven=IPv6 published=IPv6"))
        // One timeout no longer sends this car back to the family that cannot work there.
        assertEquals("IPv6", attempt { firstTcpTimeout() })
        assertEquals("IPv6", attempt { firstTcpTimeout() })
        assertEquals("IPv4", attempt { missingEventConnection(IPV4_PEER) })
        assertEquals("IPv6", nextFamily())
    }

    @Test fun oneMissingEventConnectionDoesNotMoveACarThatWorks() {
        attempt { session(IPV4_PEER) }
        assertEquals(listOf("IPv4", "IPv4", "IPv6"), List(3) { attempt { missingEventConnection(IPV4_PEER) } })
    }

    @Test fun severalMissingEventConnectionsInOneAttemptCountOnce() {
        attempt { session(IPV4_PEER) }
        attempt {
            missingEventConnection(IPV4_PEER)
            missingEventConnection(IPV4_PEER)
        }
        assertEquals("IPv4", nextFamily())
        assertEquals("IPv4 1 wlan0", prefs.getString(MANUAL_KEY, null))
    }

    // The first connection has moved the next attempt to IPv6. The session shows that IPv4 works after all.
    @Test fun aSessionLaterInTheAttemptTakesTheMoveBack() {
        repeat(2) {
            attempt {
                missingEventConnection(IPV4_PEER)
                assertEquals("IPv6", nextFamily())
                session(IPV4_PEER, afterMissingEvent = true)
            }
            assertEquals("IPv4", nextFamily())
            assertEquals("IPv4 0 wlan0", prefs.getString(MANUAL_KEY, null))
            attempt { firstTcpTimeout() } // Now proven, with one failure: the next one moves it again.
        }
        attempt {
            missingEventConnection(IPV4_PEER)
            session(IPV6_PEER, afterMissingEvent = true)
        }
        assertEquals("the session came over the family of the move", "IPv6", nextFamily())
    }

    @Test fun theSessionProvesItsOwnFamilyNotThePublishedOne() {
        assertEquals("IPv4", attempt { session(IPV6_PEER) })
        assertEquals("IPv6 0 wlan0", prefs.getString(MANUAL_KEY, null))
        assertTrue(logs.toString(), logs.contains("wireless address family proven=IPv6 published=IPv4"))
        assertFalse("the published family is left as it was", prefs.contains("hotspot_address_family"))
    }

    @Test fun aWifiDirectGroupWithANewNumberKeepsItsProof() {
        attempt(WirelessHotspotBackend.WIFI_P2P, "p2p-wlan0-0") { session(IPV4_PEER) }
        attempt(WirelessHotspotBackend.WIFI_P2P, "p2p-wlan0-1") { missingEventConnection(IPV4_PEER) }
        assertEquals("IPv4", nextFamily())
        assertEquals("IPv4 1 p2p-wlan0", prefs.getString("proven_hotspot_family_WIFI_P2P", null))
    }

    @Test fun aMissingEventConnectionOverTheFamilyThatIsNotPublishedChangesNothing() {
        assertEquals("IPv4", attempt { missingEventConnection(IPV6_PEER) })
        assertFalse(prefs.contains("hotspot_address_family"))
        assertTrue(logs.toString(), logs.contains(
            "wireless address family flip skipped published=IPv4 alternate=true connectedOver=IPv6"))
    }

    // Someone else on the network can reach SETUP before DiPlay has asked the iPhone for a session.
    @Test fun aMissingEventConnectionBeforeStartSessionChangesNothing() {
        attempt(startSessionSent = false) { missingEventConnection(IPV4_PEER) }
        assertFalse(prefs.contains("hotspot_address_family"))
    }

    @Test fun aSingleFamilyHotspotKeepsWhatIsSaved() {
        attempt(addresses = listOf(ipv4)) { firstTcpTimeout() }
        attempt(addresses = listOf(ipv4)) { missingEventConnection(IPV4_PEER) }
        assertTrue(prefs.all.toString(), prefs.all.isEmpty())
        assertEquals(listOf("connectedOver=none", "connectedOver=IPv4"), logs.filter {
            it.startsWith("wireless address family flip skipped published=IPv4 alternate=false ") }
            .map { it.substringAfterLast(' ') })
    }

    @Test fun proofIsKeptPerBackendAndHoldsForOneInterface() {
        attempt { session(IPV4_PEER) }
        attempt(backend = WirelessHotspotBackend.EXISTING_WIFI) { firstTcpTimeout() }
        assertEquals("another backend has no proof yet", "IPv6", nextFamily())
        prefs.edit().remove("hotspot_address_family").apply()
        attempt(interfaceName = "wlan1") { firstTcpTimeout() }
        assertEquals("another interface has no proof yet", "IPv6", nextFamily())
        prefs.edit().remove("hotspot_address_family").apply()
        attempt { firstTcpTimeout() }
        assertEquals("the first hotspot is still proven", "IPv4", nextFamily())
    }

    /** Runs one attempt and returns the family it published. */
    private fun attempt(
        backend: WirelessHotspotBackend = WirelessHotspotBackend.MANUAL_HOTSPOT,
        interfaceName: String = "wlan0",
        addresses: List<InetAddress> = listOf(ipv4, ipv6),
        startSessionSent: Boolean = true,
        block: Attempt.() -> Unit,
    ): String {
        val published = HotspotAddressPolicy.select(addresses, nextFamily())!!
        val attempt = Attempt(backend, interfaceName, addresses, published, startSessionSent)
        try { attempt.block() } finally { attempt.close() }
        return HotspotAddressPolicy.familyOf(published)
    }

    private fun nextFamily(): String? =
        HotspotAddressPolicy.parseFamily(prefs.getString("hotspot_address_family", null))

    private inner class Attempt(
        backend: WirelessHotspotBackend,
        interfaceName: String,
        addresses: List<InetAddress>,
        published: InetAddress,
        startSessionSent: Boolean,
    ) {
        private val media = object : AirPlayMediaHandler {}
        private val sessions = mutableListOf<AirPlaySession>()
        val controller = CarPlayController(app,
            CarPlayRuntimeConfig(mfiTarget = MfiTarget.LOCAL, transport = CarPlayTransport.WIRELESS,
                identification = Iap2IdentificationConfig(name = "test", modelIdentifier = "test", manufacturer = "test",
                    serialNumber = "test", firmwareVersion = "1", hardwareVersion = "1", carPlayUsbInterfaceNumber = 3)),
            airPlayConfig, AirPlayIdentity.generate(), PairingStore(),
            object : AirPlaySessionListener {
                override val wantsTrace = false
                override fun onDebugLog(message: String) { logs += message }
            }, media, {})

        private val listener: AirPlaySessionListener

        init {
            // What runWireless has set once StartSession is sent.
            val phase = CarPlayController::class.java.getDeclaredField("phase").apply { isAccessible = true }
            phase.set(controller, phase.type.enumConstants!!.single { (it as Enum<*>).name == "WIRELESS" })
            set("wirelessPublishedAddress", published)
            set("wirelessAddressRecovery", HotspotAddressRecovery({ addresses }, { false }, {}))
            set("wirelessHotspotInfo", WirelessHotspotInfo("Car", "12345678", Iap2WirelessSecurity.WPA_WPA2, 0, null, null,
                interfaceName, published, "Auto", backend, addresses))
            field<WirelessConnectionProof<AirPlaySession>>("wirelessConnectionProof").begin(0) {}
            if (startSessionSent) field<AtomicInteger>("wirelessStartSessionSentGeneration").set(0)
            listener = CarPlayController::class.java.getDeclaredMethod("wirelessSessionListener",
                Int::class.javaPrimitiveType, FirstTcpWatchdog::class.java).apply { isAccessible = true }
                .invoke(controller, 0, FirstTcpWatchdog(AirPlayListenerIdentity(0), { _, _ -> ({}) }, {}))
                as AirPlaySessionListener
        }

        fun firstTcpTimeout() {
            CarPlayController::class.java.getDeclaredMethod("chooseWirelessAddressFamily", Int::class.javaPrimitiveType,
                String::class.java).apply { isAccessible = true }.invoke(controller, 0, null)
        }

        /** The iPhone waited for its event connection in vain, then closed the control connection. */
        fun missingEventConnection(address: String) {
            listener.javaClass.getDeclaredMethod("onEventConnectionMissing", AirPlaySession::class.java)
                .apply { isAccessible = true }.invoke(listener, sessionSocket(address))
        }

        /** A session carried over [address]'s family proves it. */
        fun session(address: String, afterMissingEvent: Boolean = false) {
            CarPlayController::class.java.getDeclaredMethod("rememberWirelessAddressFamily",
                AirPlaySession::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(controller, sessionSocket(address), afterMissingEvent)
        }

        private fun sessionSocket(address: String): AirPlaySession {
            val server = ServerSocket(0, 1, InetAddress.getByName(address))
            val client = Socket(address, server.localPort)
            val accepted = server.accept()
            client.close()
            server.close()
            return AirPlaySession(accepted, airPlayConfig, AirPlayIdentity.generate(), PairingStore(), null,
                object : AirPlaySessionListener {}, media).also { sessions += it }
        }

        fun close() {
            sessions.forEach { it.close() }
            controller.close()
            assertTrue(controller.awaitClosed(5_000))
        }

        private fun set(name: String, value: Any?) =
            CarPlayController::class.java.getDeclaredField(name).apply { isAccessible = true }.set(controller, value)

        @Suppress("UNCHECKED_CAST")
        fun <T> field(name: String): T =
            CarPlayController::class.java.getDeclaredField(name).apply { isAccessible = true }.get(controller) as T
    }

    private companion object {
        const val IPV4_PEER = "127.0.0.1"
        const val IPV6_PEER = "::1"
        const val MANUAL_KEY = "proven_hotspot_family_MANUAL_HOTSPOT"
    }
}
