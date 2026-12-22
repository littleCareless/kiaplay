package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VehicleStateCarrierTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val secret = ByteArray(32) { it.toByte() }
    private val odometer = AtomicInteger(100)
    private val writes = AtomicInteger()
    private val protocol = VehicleStateProtocol(KiaVehicleState({ property, area ->
        if (property == 291504644 && area == 0) odometer.get().toFloat() else null
    }) { writes.incrementAndGet(); true }) {}
    private val carriers = VehicleStateChannel.Carriers()

    private fun channel(seed: String, poll: Boolean, vehicleProtocol: VehicleStateProtocol = protocol) =
        VehicleStateChannel(loopback, loopback, secret, seed, vehicleProtocol, { poll }, carriers) {}.apply { start() }

    private inner class Phone(channel: VehicleStateChannel, private val seed: String) : Closeable {
        private val socket = Socket(loopback, channel.port).apply { soTimeout = 6500 }
        private val input = DataInputStream(socket.getInputStream())
        private fun key(direction: String) = AirPlayCrypto.hkdfSha512(secret,
            "DataStream-Salt$seed".toByteArray(), "DataStream-$direction-Encryption-Key".toByteArray(), 32)
        private val cipher = ControlCipher(key("Input"), key("Output"))

        fun send(kind: Int, type: Int, wrapped: Boolean, command: String, id: Long, values: Any) {
            val inner = OpackCodec.encode(mapOf("command" to command, "transactionID" to id, "values" to values))
            val opack = OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to inner))
            val body = if (wrapped) BplistCodec.encode(mapOf("params" to mapOf("data" to opack))) else opack
            val packet = ByteBuffer.allocate(32 + body.size).putInt(32 + body.size).putInt(kind)
                .putLong(0).putInt(type).putLong(0).putInt(0).put(body)
            socket.getOutputStream().write(cipher.encrypt(packet.array()))
        }

        // These read/register responses fit in one AEAD record. Check all three carrier
        // decisions on the wire independently of the production frame parser.
        fun receive(kind: Int, type: Int, wrapped: Boolean): Map<*, *> {
            val lo = input.readUnsignedByte()
            val hi = input.readUnsignedByte()
            val record = ByteArray(2 + lo + hi * 256 + 16)
            record[0] = lo.toByte()
            record[1] = hi.toByte()
            input.readFully(record, 2, record.size - 2)
            val packet = cipher.decrypt(record).data
            val header = ByteBuffer.wrap(packet)
            assertEquals(packet.size, header.getInt(0))
            assertEquals(kind, header.getInt(4))
            assertEquals(type, header.getInt(16))
            val body = packet.copyOfRange(32, packet.size)
            val opack = if (wrapped) {
                val plist = BplistCodec.decode(body) as Map<*, *>
                (plist["params"] as Map<*, *>)["data"] as ByteArray
            } else body
            val plugin = OpackCodec.decode(opack) as Map<*, *>
            assertEquals(0L, plugin["pluginID"])
            return OpackCodec.decode(plugin["pluginData"] as ByteArray) as Map<*, *>
        }

        override fun close() = socket.close()
    }

    @Test fun passiveLaneInheritsPeerCarrierAndThenKeepsItsOwnForNotifications() {
        channel("41", false).use { normal ->
            channel("42", true).use { high ->
                Phone(normal, "41").use { n ->
                    Phone(high, "42").use { h ->
                        val ids = listOf(1798L)
                        n.send(0, COMM, true, "registerRequest", 81, ids)
                        val registration = n.receive(0, COMM, true)
                        assertEquals("registerResponse", registration["command"])
                        assertEquals(emptyMap<Long, Long>(), registration["errors"])
                        assertEquals(mapOf(1798L to 100L), registration["values"])

                        odometer.set(101)
                        val inherited = h.receive(0, COMM, true)
                        assertEquals("updateNotify", inherited["command"])
                        assertEquals(mapOf(1798L to 101L), inherited["values"])

                        h.send(ASYNC, COMMAND, false, "readRequest", 82, ids)
                        assertEquals(82L, h.receive(ASYNC, COMMAND, false)["transactionID"])
                        n.send(0, COMM, true, "readRequest", 83, ids)
                        val readback = n.receive(0, COMM, true)
                        assertEquals(83L, readback["transactionID"])
                        assertEquals(emptyMap<Long, Long>(), readback["errors"])

                        odometer.set(102)
                        val own = h.receive(ASYNC, COMMAND, false)
                        assertEquals("updateNotify", own["command"])
                        assertEquals(mapOf(1798L to 102L), own["values"])
                        assertFalse("transactionID" in own)
                    }
                }
            }
        }
    }

    @Test fun benchSetpointReachesSubscriberAndRemoteFanWriteReachesLocalPanel() {
        val store = KiaBenchStore { 0L }
        val car = KiaVehicleState(store::read) { store.execute(it).status == com.shilapi.xcertplay.hud.KiaVehicleControls.Status.SENT }
        val center = HumaxCenterVehicle(car, store::read)
        val left = KiaCenterVehicle.Climate.LEFT_TEMPERATURE
        val fan = KiaCenterVehicle.Climate.FAN
        channel("50", true, VehicleStateProtocol(car) {}).use { lane ->
            Phone(lane, "50").use { phone ->
                phone.send(0, COMM, true, "registerRequest", 1, listOf(left.iid))
                assertEquals(mapOf(left.iid to 21.5), phone.receive(0, COMM, true)["values"])
                assertEquals(true, center.set(left, 23.5))
                val update = phone.receive(0, COMM, true)
                assertEquals("updateNotify", update["command"])
                assertEquals(mapOf(left.iid to 23.5), update["values"])
                assertEquals(19f, store.read(0x25402001, 1))
                assertEquals(22.5, center.read(KiaCenterVehicle.Climate.RIGHT_TEMPERATURE))
                phone.send(0, COMM, true, "writeRequest", 2, mapOf(fan.iid to 7L))
                assertEquals(mapOf(fan.iid to 0L), phone.receive(0, COMM, true)["errors"])
                assertEquals(7L, center.read(fan))
            }
        }
    }

    @Test fun phoneSendsRawCommButReceivesCommandForRepliesAndStateChanges() {
        channel("71", true).use { channel ->
            Phone(channel, "71").use { phone ->
                phone.send(ASYNC, COMM, false, "registerRequest", 52, listOf(1798L))
                assertEquals(52L, phone.receive(ASYNC, COMMAND, false)["transactionID"])
                odometer.set(102)
                assertEquals(mapOf(1798L to 102L), phone.receive(ASYNC, COMMAND, false)["values"])
            }
        }
    }

    @Test fun unsupportedHeaderCannotDispatchAWrite() {
        channel("49", false).use { channel ->
            Phone(channel, "49").use { phone ->
                val setAc = mapOf(515L to true)
                phone.send(0, COMMAND, true, "writeRequest", 11, setAc)
                phone.send(0, COMM, false, "writeRequest", 12, setAc)
                phone.send(0x72706c79, COMM, true, "writeRequest", 13, setAc)
                phone.send(0, COMM, true, "readRequest", 14, listOf(1798L))
                assertEquals(14L, phone.receive(0, COMM, true)["transactionID"])
                assertEquals(0, writes.get())
            }
        }
    }

    private companion object {
        const val ASYNC = 0x6173796e
        const val COMMAND = 0x636d6e64
        const val COMM = 0x636f6d6d
    }
}
