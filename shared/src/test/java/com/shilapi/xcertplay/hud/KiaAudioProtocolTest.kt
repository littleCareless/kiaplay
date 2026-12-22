package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
class KiaAudioProtocolTest {
    @Test fun goldenHeaderAndSignedToneAreBigEndian() {
        assertArrayEquals(byteArrayOf(0,0,0,5,0,0,0,3,3,1,(-10).toByte()),KiaAudioProtocol.tone(3,1,-10))
        val parsed=KiaAudioProtocol.decode(KiaAudioProtocol.duck(true,20))!!
        assertEquals(9,parsed.command);assertArrayEquals(byteArrayOf(0,20),parsed.payload)
        assertArrayEquals(byteArrayOf(1,20),KiaAudioProtocol.decode(KiaAudioProtocol.duck(false,20))!!.payload)
    }
    @Test fun malformedAndOversizedFramesAreRejectedBeforeAllocation() {
        assertNull(KiaAudioProtocol.decode(ByteArray(7)))
        for(n in listOf(-1,Int.MAX_VALUE,1)) assertNull(KiaAudioProtocol.decode(ByteBuffer.allocate(8).putInt(128).putInt(n).array()))
        assertNull(KiaAudioProtocol.decode(ByteArray(4105)))
        assertNull(KiaAudioProtocol.decode(ByteBuffer.allocate(8).putInt(-1).putInt(0).array()))
    }
    @Test fun volumeEventUsesPayloadIndicesRatherThanHeaderOffsets() {
        val bytes=ByteArray(18).apply {this[0]=4;this[6]=15;this[9]=20;this[17]=30}
        val volume=KiaAudioProtocol.volumes(KiaAudioProtocol.Frame(128,bytes))!!
        assertEquals(5,volume.mainLas);assertEquals(14,volume.mixLas);assertEquals(17,volume.alertLas)
        assertEquals(15,volume.fm);assertEquals(20,volume.call);assertEquals(30,volume.emergency);assertTrue(volume.finished)
        assertNull(KiaAudioProtocol.volumes(KiaAudioProtocol.Frame(128,ByteArray(17))))
        assertNull(KiaAudioProtocol.volumes(KiaAudioProtocol.Frame(129,bytes)))
    }
    @Test fun eventPayloadIsDefensivelyCopied() {
        val bytes=byteArrayOf(1);val f=KiaAudioProtocol.Frame(16,bytes);bytes[0]=2
        assertEquals(1,f.payload[0].toInt());f.payload[0]=3;assertEquals(1,f.payload[0].toInt())
    }
    @Test(expected=IllegalArgumentException::class) fun toneRangeIsNotAnArbitraryByteWrite() { KiaAudioProtocol.tone(3,0,11) }
}
