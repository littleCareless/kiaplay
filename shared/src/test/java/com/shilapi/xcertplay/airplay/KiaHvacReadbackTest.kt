package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.hud.KiaVehicleControls
import org.junit.Assert.*
import org.junit.Test

class KiaHvacReadbackTest {
    private val readings = mutableMapOf<Pair<Int, Int>, Float>()
    private val writes = mutableListOf<KiaVehicleControls.Command>()
    private val state = KiaVehicleState({ property, area -> readings[property to area] }) {
        writes.add(it)
        true
    }

    @Test fun setpointUsesEachFrontZoneAndNeverBecomesCabinTemperature() {
        readings[624959489 to 1] = 7f
        readings[624959489 to 4] = 26f
        assertEquals(17.5, state.read(520))
        assertEquals(27.0, state.read(534))
        assertNull(state.read(521))
        assertNull(state.read(535))

        for (raw in listOf(0f, 1f, 5f, 7.5f, 27f, 254f, 255f, Float.NaN)) {
            readings[624959489 to 1] = raw
            assertNull(state.read(520))
        }
        readings[624959489 to 1] = 6f
        assertEquals(17.0, state.read(520))
        assertFalse(KiaVehicleState.fields.containsKey(521L))
        assertFalse(KiaVehicleState.fields.containsKey(535L))
    }

    @Test fun operatingStateUsesOnlyDocumentedDatcValuesAndIsReadOnly() {
        for ((raw, on) in listOf(1f to false, 2f to true, 3f to false, 4f to null, 255f to null)) {
            readings[0x21402007 to 0] = raw
            assertEquals(on, state.read(514))
        }
        assertFalse(state.write(514, true))
        assertTrue(writes.isEmpty())
    }

    @Test fun localReadoutAndWritesKeepBothEndpointsOutsideTheCafNumberField() {
        for ((raw, endpoint) in listOf(1 to "LO", 254 to "HI")) {
            readings[624959489 to 4] = raw.toFloat()
            assertEquals(endpoint, state.readSetpoint(4))
            assertNull(state.read(534))
            assertFalse(state.write(534, endpoint))
            assertTrue(state.writeSetpoint(4, endpoint))
            assertEquals(4, writes.last().area)
            assertEquals(raw, writes.last().value)
        }
        readings[624959489 to 1] = 200f
        assertNull(state.readSetpoint(1))
        assertFalse(state.writeSetpoint(0, "LO"))
        assertFalse(state.writeSetpoint(1, 14.5))
        assertFalse(state.writeSetpoint(4, "22"))
        assertEquals(2, writes.size)
    }

    @Test fun overlappingAndRapidWritesAreRejectedPerZoneWithoutQueuingAWrite() {
        var now = 100L
        val writes = KiaVehicleControls.SetpointWrites { now }
        assertTrue(writes.tryWrite(1) {
            now += 1_000  // The first HAL operation is still in flight.
            assertFalse(writes.tryWrite(1) { error("overlap") })
            assertTrue(writes.tryWrite(4) { true })
            true
        })
        now += 699
        assertFalse(writes.tryWrite(1) { error("early write") })
        now++
        assertTrue(writes.tryWrite(1) { true })
        assertTrue(writes.tryWrite(4) { true })
    }

    @Test fun eightFanPositionsRoundTripAcrossTheDifferentRxAndTxAreas() {
        for (level in 1L..8L) {
            assertTrue(state.write(525, level))
            val command = writes.last()
            assertEquals(557852680, command.feature.property)
            assertEquals(0, command.area)
            assertEquals(level.toInt() + 1, command.value)
            readings[356517120 to 117] = command.value.toFloat()
            assertEquals(level, state.read(525))
            assertEquals(true, state.read(524))
        }
        assertFalse(state.write(525, 0L))
        assertFalse(state.write(525, 9L))
        assertEquals(8, writes.size)
        readings[356517120 to 117] = 1f
        assertEquals(false, state.read(524))
        readings[356517120 to 117] = 0f
        assertNull(state.read(524))
        for (raw in listOf(0f, 1f, 2.5f, 10f, 255f)) {
            readings[356517120 to 117] = raw
            assertNull(state.read(525))
        }
    }

    @Test fun syncReadsTheGlobalDisplayStatusIndependentlyOfTheCommand() {
        assertTrue(state.write(538, true))
        assertEquals(2, writes.last().value)
        assertNull(state.read(538))
        readings[557850646 to 0] = 1f
        assertEquals(true, state.read(538))
        readings[557850646 to 0] = 2f
        assertEquals(false, state.read(538))
        readings[557850646 to 0] = 0f
        assertNull(state.read(538))
        assertTrue(state.write(538, false))
        assertEquals(1, writes.last().value)
    }

    @Test fun seatHeatingBothZonesReportOnlyMeasuredHeatingAndCannotStopVentilation() {
        readings[624959512 to 1] = 8f
        for (raw in 2..8) {
            readings[624959512 to 4] = raw.toFloat()
            assertEquals(3L, state.read(1026))
            assertEquals(true, state.read(1027))
            assertEquals((raw - 5L).coerceAtLeast(0), state.read(1030))
            assertEquals(raw >= 6, state.read(1031))
        }
        for (raw in listOf(0f, 1f, 6.5f, 9f, 255f)) {
            readings[624959512 to 4] = raw
            assertNull(state.read(1030))
            assertNull(state.read(1031))
        }
        assertEquals("seat_front_left", state.read(1028))
        assertEquals("seat_front_right", state.read(1032))
        readings[624959512 to 1] = 4f
        assertTrue(state.write(1026, 0L))
        assertTrue(state.write(1027, false))
        assertFalse(state.write(1031, false)) // right-hand status is unknown, do not write
        assertTrue(writes.isEmpty())
        assertEquals(2L, state.read(1034))
        assertNull(state.read(1035)) // CAF derives fan activity from level alone
        assertTrue(state.write(1034, 3L))
        assertEquals(5, writes.last().value)
        assertTrue(state.write(1026, 3L))
        assertEquals(8, writes.last().value)
        assertEquals(1, writes.last().area)
        readings[624959512 to 4] = 2f
        assertTrue(state.write(1038, 1L))
        assertEquals(4, writes.last().area)
        assertEquals(3, writes.last().value)
        assertFalse(state.write(1034, 4L))
        assertFalse(state.write(1038, 0.5))
        assertFalse(state.write(1039, 1L))
    }
    @Test fun bothPanelsShareLinkedTemperatureAndAutoFanThroughThePropertyBackend() {
        var now = 0L
        val bench = KiaBenchStore { now }
        val state = KiaVehicleState(bench::read) { bench.execute(it).status == KiaVehicleControls.Status.SENT }
        val center = HumaxCenterVehicle(state, state::readProperty)
        assertTrue(state.write(538, true))
        assertEquals(state.read(520), state.read(534))
        assertTrue(center.set(KiaCenterVehicle.Climate.RIGHT_TEMPERATURE, 25.0))
        assertEquals(25.0, state.read(520))
        assertEquals(25.0, state.read(534))
        now += 700
        assertTrue(state.write(520, 23.5))
        assertEquals(23.5, center.read(KiaCenterVehicle.Climate.RIGHT_TEMPERATURE))
        assertTrue(state.write(538, false))
        now += 700
        assertTrue(state.write(534, 26.0))
        assertEquals(23.5, state.read(520))
        assertEquals(26.0, state.read(534))

        assertTrue(state.write(530, true))
        assertEquals(true, state.read(526))
        val initialFan = state.read(525) as Long
        now += 700
        assertTrue(center.set(KiaCenterVehicle.Climate.RIGHT_TEMPERATURE, "HI"))
        assertEquals(8L, state.read(525))
        assertTrue(initialFan < 8)
        assertTrue(state.write(525, 2L))
        assertEquals(2L, state.read(525))
        assertEquals(false, state.read(530))
        assertEquals(false, state.read(526))
        now += 700
        assertTrue(state.write(534, 27.0))
        assertEquals(2L, state.read(525))
    }

    @Test fun bothFrontSeatsSupportIndependentMutuallyExclusiveHeatingAndVentilation() {
        val bench = KiaBenchStore { 0L }
        val state = KiaVehicleState(bench::read) { bench.execute(it).status == KiaVehicleControls.Status.SENT }
        for ((heat, vent, area) in listOf(Triple(1026L,1034L,1), Triple(1030L,1038L,4))) {
            for (level in 1L..3L) {
                assertTrue(state.write(heat, level))
                assertEquals((level + 5).toFloat(), bench.read(624959512, area))
                assertEquals(level, state.read(heat))
                assertEquals(0L, state.read(vent))
                assertTrue(state.write(vent, level))
                assertEquals((level + 2).toFloat(), bench.read(624959512, area))
                assertEquals(level, state.read(vent))
                assertEquals(0L, state.read(heat))
            }
            assertTrue(state.write(heat + 1, false))
            assertEquals(3L, state.read(vent))
            assertTrue(state.write(vent, 0L))
            assertEquals(2f, bench.read(624959512, area))
        }
    }

}
