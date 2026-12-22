package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.hud.KiaClusterTheme
import com.shilapi.xcertplay.hud.KiaVehicleControls
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.hud.KiaVehicleControls.Status
import org.junit.Assert.*
import org.junit.Test

class KiaClusterThemeTest {
    @Test fun onlyValidRxEnablesSelectionAndConfirmedValuesAlwaysComeFromAreaOne() {
        var raw: Int? = null
        val writes = mutableListOf<Triple<Int, Int, Int>>()
        fun read(id: Int, area: Int): Int? {
            assertEquals(0x2E400010, id)
            assertEquals(1, area)
            return raw
        }
        val state = KiaVehicleState({ id, area -> read(id, area)?.toFloat() }) { command ->
            KiaVehicleControls.apply(command, ::read, { id, area, value ->
                writes.add(Triple(id, area, value))
                true // transport accepts the new value even if the cluster has not acknowledged it
            }).status == Status.SENT
        }
        val center = HumaxCenterVehicle(state, state::readProperty)
        for (invalid in listOf(null, 0, -1, 4, 255)) {
            raw = invalid
            assertNull(center.clusterTheme())
            assertFalse(center.setClusterTheme(2))
        }
        raw = 2
        for (value in listOf(-1, 0, 4)) assertFalse(center.setClusterTheme(value))
        assertTrue(writes.isEmpty())
        for (value in listOf(3, 1, 2)) {
            assertTrue(center.setClusterTheme(value))
            assertEquals(raw, center.clusterTheme())
            assertEquals(Triple(0x2E400011, 1, value), writes.last())
            raw = value
            assertEquals(value, center.clusterTheme())
        }
        assertEquals(3, writes.size)
        assertNull(KiaClusterTheme.decode(2.5f))
    }

    @Test fun benchSwitchesAllThreeWithoutTemperatureThrottleOrNavigationModeWrites() {
        val bench = KiaBenchStore { 100L }
        for (theme in listOf(2, 3, 1)) {
            val result = bench.execute(KiaVehicleControls.command(Feature.CLUSTER_THEME, 1, theme))
            assertEquals(Status.SENT, result.status)
            assertEquals(theme, result.feedback)
            assertEquals(theme.toFloat(), bench.read(0x2E400010, 1))
            assertNull(bench.read(0x2E400010, 0))
            assertNull(bench.read(0x21406001, 0))
        }
    }
}
