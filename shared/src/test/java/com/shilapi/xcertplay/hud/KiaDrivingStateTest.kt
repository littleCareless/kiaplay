package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test
class KiaDrivingStateTest {
    @Test fun zeroSpeedAlsoRequiresParkOrParkingBrake() {
        assertTrue(KiaDrivingState.parked(0f,0,4,0))
        assertTrue(KiaDrivingState.parked(null,0,null,1))
        assertFalse(KiaDrivingState.parked(0f,0,8,0))
        assertFalse(KiaDrivingState.parked(null,null,4,1))
    }
    @Test fun nonzeroStandardSpeedCannotBeOverriddenByRoundedDashboardZero() {
        assertFalse(KiaDrivingState.parked(0.1f,0,4,1))
        assertFalse(KiaDrivingState.parked(-0.1f,0,4,1))
        assertFalse(KiaDrivingState.parked(Float.NaN,0,4,1))
        assertFalse(KiaDrivingState.parked(Float.POSITIVE_INFINITY,0,4,1))
    }
}
