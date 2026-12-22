package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import com.shilapi.xcertplay.hud.KiaVehicleControls
import java.io.DataInputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class KiaVehicleStateTest {
    private val writes = mutableListOf<KiaVehicleControls.Command>()
    private var ac: Float? = 0f
    private val car = KiaVehicleState({ prop, area ->
        if (prop == 354419973 && area == 117) ac else null
    }) { writes.add(it); true }
    private val protocol = VehicleStateProtocol(car) {}

    private fun request(command: String, id: Long, values: Any? = null): ByteArray =
        OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to OpackCodec.encode(mapOf(
            "command" to command, "transactionID" to id, "values" to values))))
    private fun unpack(bytes: ByteArray): Map<*, *> {
        val envelope = OpackCodec.decode(bytes) as Map<*, *>
        return OpackCodec.decode(envelope["pluginData"] as ByteArray) as Map<*, *>
    }

    @Test fun configWithoutTransactionAdvertisesOnlyMeasuredInitialValuesAndThemeResources() {
        val inputs = mapOf((0x25402001 to 1) to 15f, (0x25402001 to 4) to 254f, (0x15200505 to 117) to 0f)
        val car = KiaVehicleState({ id, area -> inputs[id to area] }, pairingTheme = KiaVehicleState.referenceTheme) { false }
        val req = OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to OpackCodec.encode(mapOf("command" to "configRequest"))))
        val response = unpack(VehicleStateProtocol(car) {}.receive(req)!!)
        assertEquals("configResponse", response["command"])
        assertTrue(response.containsKey("transactionID"))
        assertNull(response["transactionID"])
        val accessories = (response["values"] as Map<*, *>)["accessories"] as List<*>
        val fields = accessories.flatMap { (it as Map<*, *>)["services"] as List<*> }
            .flatMap { (it as Map<*, *>)["characteristics"] as List<*> }
            .map { it as Map<*, *> }.associateBy { it["iid"] }
        assertEquals(false, fields.getValue(515L)["initialValue"])
        assertEquals(21.5, fields.getValue(520L)["initialValue"])
        assertFalse(fields.getValue(534L).containsKey("initialValue"))
        assertFalse(fields.containsKey(521L))
        for (iid in listOf(770L, 771L, 772L)) {
            assertEquals("DB12Coupe", fields.getValue(iid)["initialValue"])
            assertEquals(false, fields.getValue(iid)["mutable"])
        }
    }

    @Test fun acceptsOnlyNegotiatedFeatureOnConfiguredVehicle() {
        val config = AirPlayConfig("name", "id", "bt", "1", AirPlayDisplayConfig(1280, 720))
        val offer = listOf(KiaVehicleState.FEATURE)
        assertFalse(KiaVehicleState.FEATURE in setupEnabledFeatures(config, offer))
        assertFalse("vehicleStateProtocolInfo" in AirPlayInfoPlist.build(config))
        val kia = config.copy(kiaVehicle = car, cluster = AirPlayDisplayConfig(1280, 720))
        assertFalse(KiaVehicleState.FEATURE in setupEnabledFeatures(kia, emptyList<String>()))
        assertTrue(KiaVehicleState.FEATURE in setupEnabledFeatures(kia, offer))
        val info = BplistCodec.decode(BplistCodec.encode(AirPlayInfoPlist.build(kia))) as Map<*, *>
        assertNotNull(info["vehicleStateProtocolInfo"])
        val panels = (info["displayPanels"] as List<*>).map { it as Map<*, *> }
        assertEquals(2, panels.size)
        assertFalse("displayPlugins" in panels.first())
        val instruments = panels.single { it["properties"] == listOf("showsInstruments") }
        assertEquals(emptyList<Any>(), instruments["initialVideoStreams"])
        val plugin = (instruments["displayPlugins"] as List<*>).single() as Map<*, *>
        assertEquals(emptyList<String>(), plugin["videoStreams"])
    }

    @Test fun remoteBatchValidatesEachIidAndDoesNotRepeatActuation() {
        val frame = request("writeRequest", 12345678901L, mapOf(520 to 22.5, 534 to 20.0, 538 to true,
            515 to 7, 525 to 4294967297L, 1798 to 5000, 123456 to 1))
        val response = unpack(protocol.receive(frame)!!)
        assertEquals("writeResponse", response["command"])
        assertEquals(12345678901L, response["transactionID"])
        assertEquals(mapOf(520L to 0L, 534L to 0L, 538L to 0L, 515L to -6727L, 525L to -6727L,
            1798L to -6727L, 123456L to -6727L), response["errors"])
        assertEquals(listOf(Triple(624961539,1,17), Triple(624961539,4,12), Triple(557852677,0,2)),
            writes.map { Triple(it.feature.property,it.area,it.value) })
        assertEquals(response, unpack(protocol.receive(frame)!!))
        assertEquals(3, writes.size)
    }

    @Test fun registrationReportsReadbackAndDoesNotEchoWriteOrStaleState() {
        val response = unpack(protocol.receive(request("registerRequest", 2, listOf(515, 1798)))!!)
        assertEquals(mapOf(515L to false), response["values"])
        assertEquals(mapOf(1798L to -6727L), response["errors"])
        protocol.receive(request("writeRequest", 3, mapOf(515 to true)))
        assertNull(protocol.updates())
        ac = 1f
        assertEquals(mapOf(515L to true), unpack(protocol.updates()!!)["values"])
        ac = null
        assertNull(protocol.updates())
        assertEquals(mapOf(515L to -6727L), unpack(protocol.receive(request("readRequest", 5, listOf(515)))!!)["errors"])
        ac = 1f
        assertEquals(mapOf(515L to true), unpack(protocol.updates()!!)["values"])
        protocol.receive(request("unregisterRequest", 4, listOf(515)))
        ac = 1f
        assertNull(protocol.updates())
    }

    @Test fun encryptedSocketPreservesSyncTokenAndReturnsCafResponseAcrossSplitFrames() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val shared = ByteArray(32) { it.toByte() }
        fun key(dir: String) = AirPlayCrypto.hkdfSha512(shared, "DataStream-Salt42".toByteArray(),
            "DataStream-$dir-Encryption-Key".toByteArray(), 32)
        val phone = ControlCipher(key("Input"), key("Output"))
        VehicleStateChannel(loopback, loopback, shared, "42", protocol, { true }) {}.use { channel ->
            channel.start()
            Socket(loopback, channel.port).use { socket ->
                socket.soTimeout = 3000
                val raw = request("readRequest", 39, listOf(515))
                val body = BplistCodec.encode(mapOf("params" to mapOf("data" to raw)))
                val wire = ByteBuffer.allocate(32 + body.size).putInt(32 + body.size)
                    .putInt(0x73796e63).putLong(0).putInt(0x636d6e64).putLong(9876).putInt(0).put(body).array()
                socket.getOutputStream().apply {
                    write(phone.encrypt(wire.copyOfRange(0, 13)))
                    write(phone.encrypt(wire.copyOfRange(13, wire.size)))
                }
                val input = DataInputStream(socket.getInputStream())
                fun packet(): ByteArray {
                    val lo = input.readUnsignedByte()
                    val hi = input.readUnsignedByte()
                    val record = ByteArray(2 + lo + hi * 256 + 16)
                    record[0] = lo.toByte(); record[1] = hi.toByte()
                    input.readFully(record, 2, record.size - 2)
                    return phone.decrypt(record).data
                }
                val ack = ByteBuffer.wrap(packet())
                assertEquals(0x72706c79, ack.getInt(4))
                assertEquals(9876L, ack.getLong(20))
                val answer = packet()
                val root = BplistCodec.decode(answer.copyOfRange(32, answer.size)) as Map<*, *>
                val response = unpack((root["params"] as Map<*, *>)["data"] as ByteArray)
                assertEquals("readResponse", response["command"])
                assertEquals(mapOf(515L to false), response["values"])
                channel.close()
                assertEquals(-1, input.read())
            }
        }
    }

    @Test fun opackThreeByteDataLengthMatchesWire() {
        val data = ByteArray(65536)
        val bytes = OpackCodec.encode(data)
        assertArrayEquals(byteArrayOf(0x93.toByte(), 0, 0, 1), bytes.copyOf(4))
        assertArrayEquals(data, OpackCodec.decode(bytes) as ByteArray)
    }

    @Test fun closedChannelCannotSubmitQueuedCommands() {
        var calls = 0
        val batch = request("writeRequest", 8, mapOf(515 to true, 538 to false))
        assertNull(protocol.receive(batch) { ++calls <= 2 })
        assertEquals(1, writes.size)
        assertNotNull(protocol.receive(batch))
        assertEquals(listOf(KiaVehicleControls.Feature.AC, KiaVehicleControls.Feature.SYNC), writes.map { it.feature })
    }

    @Test fun hostileContainersAreBoundedBeforeDispatch() {
        val deep = ByteArray(1024) { 0xd1.toByte() } + byteArrayOf(0x08)
        assertThrows(IllegalArgumentException::class.java) { protocol.receive(deep) }
        assertTrue(writes.isEmpty())
    }
}
