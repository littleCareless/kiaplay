package com.shilapi.xcertplay.airplay

import com.shilapi.xcertplay.hud.KiaDrivingState
import com.shilapi.xcertplay.hud.KiaSetpointMonitor
import org.junit.Assert.*
import org.junit.Test

class KiaCenterVehicleTest {
    @Test fun readsEngineeringUnitsAndKeepsOutsideSeparateFromBothSetpoints() {
        val values = mutableMapOf(KiaDrivingState.SPEED to -10f, KiaDrivingState.GEAR to 2f,
            0x11600305 to 710f, 0x21402003 to 55f)
        val state = KiaVehicleState({ prop, _ -> if (prop == 291504644) 1780.3f else 1f }) { error("unexpected write") }
        val center = HumaxCenterVehicle(state) { prop, area -> assertEquals(0, area); values[prop] }
        assertEquals(KiaCenterVehicle.Driving(36, "R", 1780, 710, 15), center.driving())
        assertEquals("LO", center.read(KiaCenterVehicle.Climate.RIGHT_TEMPERATURE))
        values[0x21402003] = 255f
        values[0x11600305] = Float.NaN
        values.remove(KiaDrivingState.GEAR)
        values.remove(KiaDrivingState.SPEED)
        assertEquals(KiaCenterVehicle.Driving(null, null, 1780, null, null), center.driving())
    }

    @Test fun filtersSubscriptionEventsByBothPropertyAndArea() {
        fun line(prop: Int, area: Int, raw: Int) = "#### prop = [$prop], area = [$area], value = [$raw]"
        val id = KiaSetpointMonitor.PROPERTY
        assertEquals(1 to 1f, KiaSetpointMonitor.parse(line(id, 1, 1)))
        assertEquals(4 to 254f, KiaSetpointMonitor.parse(line(id, 4, 254)))
        assertNull(KiaSetpointMonitor.parse(line(id + 1, 4, 10)))
        assertNull(KiaSetpointMonitor.parse(line(id, 117, 16)))
        assertNull(KiaSetpointMonitor.parse("Cannot subscribe to VHAL"))
        assertEquals(11f, KiaSetpointMonitor.read(4) { 11f })
    }
}
