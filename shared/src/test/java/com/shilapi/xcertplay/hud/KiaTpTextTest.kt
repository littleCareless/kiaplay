package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test
class KiaTpTextTest {
    @Test fun destinationAndWaypointsUseActualIndicesRatherThanTurnBits() {
        assertArrayEquals(byteArrayOf(0xf4.toByte(),0,0x53,0x17,0x4e,0xac.toByte()),KiaTpText.destination(0,"北京"))
        for(i in 1..7) assertEquals(i,KiaTpText.destination(i,"路")[1].toInt())
    }
    @Test fun clearAndNulAreExactlyTwoZeroTextBytes() {
        assertArrayEquals(byteArrayOf(0xf4.toByte(),0,0,0),KiaTpText.destination(0,""))
        assertArrayEquals(KiaTpText.destination(0,""),KiaTpText.destination(0,"\u0000"))
    }
    @Test fun lengthCapDoesNotSplitSurrogatesOrAddTerminator() {
        val text="a".repeat(126)+"🚗"
        val frame=KiaTpText.destination(0,text)
        assertEquals(254,frame.size)
        assertEquals("a".repeat(126),frame.copyOfRange(2,frame.size).toString(Charsets.UTF_16BE))
        assertEquals(256,KiaTpText.destination(0,"a".repeat(500)).size)
    }
    @Test(expected=IllegalArgumentException::class) fun invalidIndexRejected() { KiaTpText.destination(8,"目的地") }
}
