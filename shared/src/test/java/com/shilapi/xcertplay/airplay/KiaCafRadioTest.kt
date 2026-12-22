package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.KiaRadio.Band
import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import org.junit.Assert.*
import org.junit.Test

class KiaCafRadioTest {
    private var active: Band? = null
    private var accept = true
    private val actions = mutableListOf<String>()
    private val radio = KiaCafRadio({ active }, { actions.add(it.name); accept },
        { band, frequency -> actions.add("${band.name}/$frequency"); accept })
    private val car = KiaVehicleState({ _, _ -> null }, radio) { false }
    private val caf = VehicleStateProtocol(car) {}
    private val fm = mapOf("sourceIdentifier" to "FM", "frequency" to 94_800)
    private val am = mapOf("identifier" to "AM")
    private fun request(command: String, tx: Long, values: Any? = null) =
        OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to OpackCodec.encode(
            mapOf("command" to command, "transactionID" to tx, "values" to values))))
    private fun unpack(bytes: ByteArray): Map<*, *> {
        val plugin = OpackCodec.decode(bytes) as Map<*, *>
        return OpackCodec.decode(plugin["pluginData"] as ByteArray) as Map<*, *>
    }

    @Test fun onlyAdvertisesSourcesAndControlsAvailableOnThisUnit() {
        val empty = KiaVehicleState({ _, _ -> null }) { false }
        assertFalse(empty.sessionFields.containsKey(4354L))
        val req = request("configRequest", 1)
        val advertised = (unpack(caf.receive(req)!!)["values"] as Map<*, *>)["accessories"] as List<*>
        val info = AirPlayInfoPlist.build(AirPlayConfig("Kia", "id", "bt", "1", AirPlayDisplayConfig(800, 480),
            kiaVehicle = car))["vehicleStateProtocolInfo"] as Map<*, *>
        val plugin = (info["pluginConfigs"] as List<*>).single() as Map<*, *>
        // Normalize the pre-SETUP description to the numeric types used by OPACK.
        assertEquals(OpackCodec.decode(OpackCodec.encode(plugin["accessories"])), advertised)
        val services = advertised.map { it as Map<*, *> }.flatMap { it["services"] as List<*> }
            .map { it as Map<*, *> }
        val sources = services.filter { it["type"] == 0x14000006L }
        assertEquals(listOf("FM", "AM"), sources.map { source ->
            val fields = (source["characteristics"] as List<*>).map { it as Map<*, *> }
            assertEquals(setOf(0x30000019L, 0x30000001L), fields.map { it["type"] }.toSet())
            fields.first()["initialValue"]
        })
        val now = services.single { it["type"] == 0x14000001L }
        val controls = (now["controls"] as List<*>).map { it as Map<*, *> }
        assertEquals(setOf(0x0F00004CL, 0x0F00004DL), controls.map { it["type"] }.toSet())
        val unsupported = unpack(VehicleStateProtocol(empty) {}.receive(request("controlRequest", 2, mapOf(4365 to fm)))!!)
        assertEquals(mapOf(4365L to -6735L), unsupported["errors"])
    }

    @Test fun readsRealActiveBandAndDoesNotPredictStationOrPlaybackAfterControl() {
        val sub = unpack(caf.receive(request("registerRequest", 1, listOf(4098, 4106, 4354, 4102, 4359)))!!)
        assertEquals(mapOf(4098L to "FM", 4106L to "AM"), sub["values"])
        assertEquals(mapOf(4354L to -6727L, 4102L to -6727L, 4359L to -6727L), sub["errors"])
        val sent = unpack(caf.receive(request("controlRequest", 2, mapOf(4365 to fm)))!!)
        assertEquals(mapOf(4365L to null), sent["values"])
        assertEquals(emptyMap<Long, Long>(), sent["errors"])
        assertNull(caf.updates())
        active = Band.AM
        assertEquals(mapOf(4354L to "AM"), unpack(caf.updates()!!)["values"])
        active = null
        assertNull(caf.updates())
        val unknown = unpack(caf.receive(request("readRequest", 3, listOf(4354)))!!)
        assertEquals(mapOf(4354L to -6727L), unknown["errors"])
    }

    @Test fun retryFinishesInterruptedBatchWithoutSubmittingTheSameTunerActionTwice() {
        val req = request("controlRequest", 8, linkedMapOf(4365 to fm, 4366 to am))
        var checks = 0
        assertNull(caf.receive(req) { ++checks <= 2 })
        assertEquals(listOf("FM/94800"), actions)
        val replay = unpack(caf.receive(req)!!)
        assertEquals(mapOf(4365L to null, 4366L to null), replay["values"])
        assertEquals(replay, unpack(caf.receive(req)!!))
        val reused = unpack(caf.receive(request("controlRequest", 8, mapOf(4366 to mapOf("identifier" to "FM"))))!!)
        assertEquals(mapOf(4366L to -6727L), reused["errors"])
        assertEquals(listOf("FM/94800", "AM"), actions)
    }

    @Test fun validatesExactFrequencyBandAndSupportedActionsBeforeDispatch() {
        val bad = listOf(fm + ("frequency" to 94_850), fm + ("frequency" to 4_295_062_096L),
            fm + ("frequency" to 94_800.5), fm - "sourceIdentifier", fm + ("sourceIdentifier" to "AM"),
            fm + ("sourceIdentifier" to "DAB"))
        bad.forEachIndexed { index, args ->
            val result = unpack(caf.receive(request("controlRequest", index.toLong(), mapOf(4365 to args)))!!)
            assertEquals(mapOf(4365L to -6727L), result["errors"])
        }
        val unsupported = unpack(caf.receive(request("controlRequest", 9, mapOf(4362 to null)))!!)
        assertEquals(mapOf(4362L to -6735L), unsupported["errors"])
        assertTrue(actions.isEmpty())
        accept = false
        val refused = request("controlRequest", 10, mapOf(4366 to am))
        assertEquals(mapOf(4366L to -6727L), unpack(caf.receive(refused)!!)["errors"])
        assertEquals(mapOf(4366L to -6727L), unpack(caf.receive(refused)!!)["errors"])
        assertEquals(listOf("AM"), actions)
    }
}
