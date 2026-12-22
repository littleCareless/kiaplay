package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.KiaCenterSettings
import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class KiaCenterOptInTest {
    @Test fun benchRequiresDebugHandsetAndMasterAndSharesStateAcrossScreens() {
        val app = RuntimeEnvironment.getApplication()
        val info = app.applicationInfo
        val debug = android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE
        org.robolectric.shadows.ShadowBuild.setDevice("marble")
        org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi")
        info.flags = info.flags and debug.inv()
        KiaCenterSettings.setEnabled(app, true)
        assertNull(KiaVehicleState.forDevice(app))
        info.flags = info.flags or debug
        val car = requireNotNull(KiaVehicleState.forDevice(app))
        val config = AirPlayConfig("Kia", "id", "bt", "1", AirPlayDisplayConfig(1280, 720), kiaVehicle = car)
        assertEquals("Center_Display", config.mainDisplayId)

        val center = requireNotNull(KiaCenterVehicle.forDevice(app))
        assertTrue(car.write(515L, false))
        assertEquals(false, center.read(KiaCenterVehicle.Climate.AC))
        assertEquals(0L, car.radio!!.control(4365, mapOf("sourceIdentifier" to "AM", "frequency" to 999L)))
        assertEquals("AM · 999 kHz", KiaBenchVehicle.radioDisplay(app))
        KiaCenterSettings.setEnabled(app, false)
        assertNull(KiaVehicleState.forDevice(app))
        assertNull(car.read(515L))
        assertEquals(AirPlayInfoPlist.MAIN_UUID, config.mainDisplayId)
        assertFalse(center.set(KiaCenterVehicle.Climate.FAN, 8L))
        assertNull(KiaBenchVehicle.radioDisplay(app))
        org.robolectric.shadows.ShadowBuild.setDevice("dl3n_t3113c")
        assertFalse(KiaBenchVehicle.supported(app))
    }

    @Test fun capabilityAndExistingSubscriptionsStopWhenTurnedOff() {
        val app = RuntimeEnvironment.getApplication()
        var reads = 0
        var writes = 0
        val vehicle = KiaVehicleState({ _, _ -> reads++; 1f }, settingsContext = app) { writes++; true }
        val config = AirPlayConfig("Kia", "id", "bt", "1", AirPlayDisplayConfig(1280, 720), kiaVehicle = vehicle)
        val protocol = VehicleStateProtocol(vehicle) {}
        fun request(name: String, values: Any): ByteArray {
            val inner = OpackCodec.encode(mapOf("command" to name, "transactionID" to 1L, "values" to values))
            return OpackCodec.encode(mapOf("pluginID" to 0L, "pluginData" to inner))
        }
        val offer = listOf(KiaVehicleState.FEATURE)
        assertFalse(KiaCenterSettings.enabled(app))
        assertFalse("vehicleStateProtocolInfo" in AirPlayInfoPlist.build(config))
        assertFalse(KiaVehicleState.FEATURE in setupEnabledFeatures(config, offer))
        val register = request("registerRequest", listOf(515L))
        assertNull(protocol.receive(register))
        assertEquals(0, reads)
        KiaCenterSettings.setEnabled(app, true)
        assertTrue("vehicleStateProtocolInfo" in AirPlayInfoPlist.build(config))
        val configurationReads = reads
        assertTrue(configurationReads > 0)
        assertTrue(KiaVehicleState.FEATURE in setupEnabledFeatures(config, offer))
        assertNotNull(protocol.receive(register))
        assertEquals(configurationReads + 1, reads)
        KiaCenterSettings.setEnabled(app, false)
        assertFalse("vehicleStateProtocolInfo" in AirPlayInfoPlist.build(config))
        assertNull(protocol.updates())
        assertNull(protocol.receive(request("writeRequest", mapOf(515L to true))))
        assertNull(vehicle.readProperty(0x25402001, 1))
        assertEquals(configurationReads + 1, reads)
        assertEquals(0, writes)
    }
}
