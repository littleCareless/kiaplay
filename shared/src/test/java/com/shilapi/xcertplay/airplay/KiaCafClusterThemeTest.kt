package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.KiaCenterSettings
import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import com.shilapi.xcertplay.hud.KiaVehicleControls
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "zh-rCN")
class KiaCafClusterThemeTest {
    @Test fun projectedPickerExposesThreeImagesAndOnlyWritesAnExplicitSelection() {
        val app = RuntimeEnvironment.getApplication()
        KiaCenterSettings.setEnabled(app, true)
        var rx: Float? = 0f
        val commands = mutableListOf<KiaVehicleControls.Command>()
        val labels = listOf("neo", "connected", "galactic")
        val previews = listOf(byteArrayOf(10), byteArrayOf(20), byteArrayOf(30))
        val state = KiaVehicleState({ id, area -> if (id == 0x2E400010 && area == 1) rx else null },
            settingsContext = app, loadTheme = { KiaCafClusterTheme("Cluster", labels, previews) }) { command ->
            KiaVehicleControls.apply(command, { _, _ -> rx?.toInt() }, { _, _, _ ->
                commands.add(command)
                true
            }).status == KiaVehicleControls.Status.SENT
        }
        fun decode(bytes: ByteArray): Map<*, *> =
            OpackCodec.decode((OpackCodec.decode(bytes) as Map<*, *>)["pluginData"] as ByteArray) as Map<*, *>
        val protocol = VehicleStateProtocol(state) {}
        var tx = 0
        fun request(name: String, values: Any? = null): Map<*, *> {
            val inner = OpackCodec.encode(mapOf("command" to name, "transactionID" to ++tx, "values" to values))
            return decode(protocol.receive(OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to inner)))!!)
        }
        fun services(): List<Map<*, *>> {
            val accessories = (request("configRequest")["values"] as Map<*, *>)["accessories"] as List<*>
            return accessories.map { it as Map<*, *> }.filter { it["type"] == 0x05000001L }.flatMap {
                (it["services"] as List<*>).map { service -> service as Map<*, *> }
            }
        }
        assertTrue(services().isEmpty())
        assertFalse(state.write(KiaCafClusterTheme.SELECTED, 0L))
        rx = 2f
        val picker = services().single { it["type"] == 0x16000016L }
        val fields = (picker["characteristics"] as List<*>).map { it as Map<*, *> }.associateBy { it["type"] }
        assertEquals(labels, fields.getValue(0x36000007L)["initialValue"])
        val images = fields.getValue(0x30000018L)["initialValue"] as List<*>
        assertEquals(3, images.size)
        previews.forEachIndexed { index, bytes -> assertArrayEquals(bytes, images[index] as ByteArray) }
        val selection = fields.getValue(0x36000008L)
        val iid = selection["iid"] as Long
        val hidden = fields.getValue(0x36000023L)["iid"] as Long
        assertEquals(1L, selection["initialValue"])
        assertEquals(true, selection["writable"])
        request("registerRequest", listOf(iid, hidden))
        assertTrue(commands.isEmpty())
        for (bad in listOf(-1L, 3L, 1.5, true)) assertFalse(state.write(iid, bad))
        for (index in listOf(2L, 0L, 1L)) {
            val old = rx
            assertEquals(mapOf(iid to 0L), request("writeRequest", mapOf(iid to index))["errors"])
            assertEquals(0x2E400011, commands.last().feature.property)
            assertEquals(1, commands.last().area)
            assertEquals(index.toInt() + 1, commands.last().value)
            assertEquals(old!!.toLong() - 1, state.read(iid))
            assertNull(protocol.updates())
            rx = index.toFloat() + 1
            assertEquals(mapOf(iid to index), decode(protocol.updates()!!)["values"])
        }
        rx = 0f
        assertEquals(mapOf(hidden to true), decode(protocol.updates()!!)["values"])
        assertNull(state.read(iid))
        assertFalse(state.write(iid, 2L))
        assertEquals(3, commands.size)
        KiaCenterSettings.setEnabled(app, false)
        assertFalse(state.write(iid, 1L))
    }
}
