package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.KiaRadio.Band
import com.shilapi.xcertplay.hud.KiaVehicleControls
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.hud.KiaVehicleControls.Status
import org.junit.Assert.*
import org.junit.Test

class KiaCarPreferencesTest {
    @Test fun onlySupportedUsmSwitchesWriteAndTheyReturnActualFeedback() {
        val signals = listOf(
            Triple(Feature.WELCOME_SOUND, 0x21408043, 0x21408838),
            Triple(Feature.HEADLAMP_DELAY, 0x21408022, 0x21408809),
            Triple(Feature.WIPER_LIGHT_DISPLAY, 0x21408044, 0x21408839),
        )
        for ((feature, rxId, txId) in signals) {
            var rx: Int? = null
            val seen = mutableListOf<Triple<Int, Int, Int>>()
            val command = KiaVehicleControls.command(feature, 0, 2)
            fun change() = KiaVehicleControls.apply(command, { prop, area ->
                assertEquals(rxId, prop)
                assertEquals(0, area)
                rx
            }, { prop, area, v -> seen.add(Triple(prop, area, v)); true })
            for (bad in listOf(null, 0, 3)) {
                rx = bad
                assertEquals(Status.UNSUPPORTED, change().status)
            }
            assertTrue(seen.isEmpty())
            rx = 1
            assertEquals(1, change().feedback)
            assertEquals(listOf(Triple(txId, 0, 2)), seen)
            val bench = KiaBenchStore { 0L }
            assertEquals(2, bench.execute(command).feedback)
            assertEquals(2f, bench.read(rxId, 0))
            assertEquals(1, bench.execute(KiaVehicleControls.command(feature, 0, 1)).feedback)
        }
    }

    @Test fun bandSelectionReadsTheActiveTunerAndRejectsInvalidInput() {
        var active: Band? = null
        val writes = mutableListOf<Band>()
        val radio = KiaCafRadio({ active }, { writes.add(it); true }, { _, _ -> false })
        assertNull(radio.bandIndex())
        for (bad in listOf(null, false, 0.0, -1L, 2L)) assertFalse(radio.writeBand(bad))
        assertTrue(writes.isEmpty())
        assertTrue(radio.writeBand(1L))
        assertEquals(listOf(Band.AM), writes)
        assertNull(radio.bandIndex())
        active = Band.AM
        assertEquals(1L, radio.bandIndex())
        assertTrue(radio.writeBand(0L))
        assertEquals(1L, radio.bandIndex())
        active = Band.FM
        assertEquals(0L, radio.bandIndex())
        assertEquals(listOf(Band.AM, Band.FM), writes)
    }
}
