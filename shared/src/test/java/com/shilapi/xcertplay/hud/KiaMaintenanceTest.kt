package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test
class KiaMaintenanceTest {
    private val baseline=KiaMaintenance.Baseline(10000.0,86400000,5000,180)
    @Test fun exact95PercentThresholdUsesOdometerDifferenceRatherThanSpeedIntegration() {
        assertFalse(KiaMaintenance.evaluate(baseline,14749.0,86400000).due)
        assertTrue(KiaMaintenance.evaluate(baseline,14750.0,86400000).due)
        assertEquals(95.0,KiaMaintenance.evaluate(baseline,14750.0,86400000).distancePercent!!,0.0001)
    }
    @Test fun daysAreWholeEpochDaysAndClockRollbackClampsToZero() {
        assertEquals(0L,KiaMaintenance.evaluate(baseline,null,0).days)
        assertFalse(KiaMaintenance.evaluate(baseline,null,86400000+170*86400000L+86399999).due)
        assertTrue(KiaMaintenance.evaluate(baseline,null,86400000+171*86400000L).due)
    }
    @Test fun invalidOrRolledBackOdometerCannotTriggerDistanceReminder() {
        for(value in listOf(1677721.5,16777215.0,Double.NaN,Double.POSITIVE_INFINITY,9999.0)) {
            val result=KiaMaintenance.evaluate(baseline,value,86400000)
            assertNull(result.distancePercent);assertFalse(result.due)
        }
        assertFalse(KiaMaintenance.evaluate(baseline,15000.0,86400000,true).due)
    }
}
