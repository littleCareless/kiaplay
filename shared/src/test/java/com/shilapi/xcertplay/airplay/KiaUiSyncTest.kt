package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import org.junit.Assert.*
import org.junit.Test

class KiaUiSyncTest {
    private fun frame(display: String, kind: Int, sequence: Int, extra: Map<String, Any> = emptyMap()): ByteArray {
        val header = mapOf("type" to kind, "ssn" to 1, "psn" to sequence) + extra
        return OpackCodec.encode(mapOf("displayUUID" to display, "data" to BplistCodec.encode(header)))
    }
    private fun decode(bytes: ByteArray): Map<*, *> =
        BplistCodec.decode((OpackCodec.decode(bytes) as Map<*, *>)["data"] as ByteArray) as Map<*, *>
    private fun command(header: Map<*, *>) = BplistCodec.decode(header["data"] as ByteArray) as Map<*, *>

    @Test fun clusterNegotiatesManifestSelectionAndNewStreamRestartsTheSequence() {
        val choices = KiaUiSync.Choices()
        val cluster = KiaThemeLayouts.CLUSTER
        val reset = frame(cluster, 0, 1, mapOf("id" to "peer"))
        val complete = frame(cluster, 1, 1, mapOf("version" to 2, "id" to "peer"))
        val sync = KiaUiSync(choices)
        assertTrue(sync.receive(complete).isEmpty())
        val handshake = sync.receive(reset).single()
        assertArrayEquals(handshake, sync.receive(reset).single())
        val welcome = sync.receive(complete).map(::decode)
        assertEquals(listOf(1L, 2L, 2L, 2L), welcome.map { it["type"] })
        assertEquals(listOf(17L, 5L, 7L), welcome.drop(1).map { command(it)["type"] })
        assertEquals(6, KiaThemeLayouts.cluster.size)
        val layout = KiaThemeLayouts.cluster.values.elementAt(1)
        fun choose(seq: Int, palette: String) {
            val data = BplistCodec.encode(mapOf("type" to 3, "data" to mapOf("layoutID" to layout.id, "paletteID" to palette)))
            assertEquals(3L, decode(sync.receive(frame(cluster, 2, seq, mapOf("data" to data))).single())["type"])
        }
        choose(2, "red")
        choose(3, "unavailable")
        val next = KiaUiSync(choices)
        assertEquals(1L, decode(next.receive(reset).single())["ssn"])
        val requested = command(decode(next.receive(complete)[2]))["data"] as Map<*, *>
        assertEquals(layout.id, requested["layoutID"])
        assertEquals("red", requested["paletteID"])
        assertEquals(mapOf(layout.mapZone to layout.mapComponent), requested["activeComponents"])
    }

    @Test fun centerDoesNotOfferClusterThemesAndUnknownDisplayGetsNoCommands() {
        val sync = KiaUiSync()
        assertTrue(sync.receive(frame("unknown", 0, 1)).isEmpty())
        assertEquals(1, sync.receive(frame(KiaThemeLayouts.CENTER, 0, 1)).size)
        val replies = sync.receive(frame(KiaThemeLayouts.CENTER, 1, 1))
        assertEquals(2, replies.size)
        assertEquals(7L, command(decode(replies.last()))["type"])
    }
}
