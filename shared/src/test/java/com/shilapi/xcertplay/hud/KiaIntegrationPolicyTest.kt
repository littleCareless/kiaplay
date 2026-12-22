package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test

class KiaIntegrationPolicyTest {
    @Test fun invalidSourceReadCannotBecomeARestoreValue() {
        val lease=SourceValueLease({-1},{fail("Invalid source must not be written");false},{null},{fail("Invalid source must not be journaled");false})
        assertFalse(lease.claim())
    }
    @Test fun vehicleAppearanceCombinesBothSensorsAndRespectsManualPreferences() {
        assertEquals(true,KiaVehiclePlatform.nightValue(0,1,1))
        assertEquals(true,KiaVehiclePlatform.nightValue(0,0,2))
        assertEquals(false,KiaVehiclePlatform.nightValue(0,0,1))
        assertNull(KiaVehiclePlatform.nightValue(0,null,1))
        assertNull(KiaVehiclePlatform.nightValue(0,0,3))
        assertEquals(false,KiaVehiclePlatform.nightValue(1,1,2))
        assertEquals(true,KiaVehiclePlatform.nightValue(2,0,1))
    }
    @Test fun sourceLeaseJournalsBeforeClaimAndRestoresOnEnd() {
        var current:Int?=8;var previous:Int?=null
        val writes= mutableListOf<Int>()
        val lease=SourceValueLease({current},{value->assertNotNull(previous);current=value;writes+=value;true},{previous},{previous=it;true})
        assertTrue(lease.claim());assertEquals(110,current);assertEquals(8,previous)
        assertTrue(lease.claim());assertEquals(listOf(110),writes)
        assertTrue(lease.restore());assertEquals(8,current);assertNull(previous)
    }
    @Test fun anotherSourcesValueIsNeverOverwrittenByRestore() {
        var current:Int?=8;var previous:Int?=null;val writes=mutableListOf<Int>()
        val lease=SourceValueLease({current},{current=it;writes+=it;true},{previous},{previous=it;true})
        lease.claim();current=12
        assertTrue(lease.restore());assertEquals(listOf(110),writes);assertEquals(12,current);assertNull(previous)
    }
    @Test fun missingReadOrFailedJournalCannotClaimAndFailedRestoreKeepsRecoveryRecord() {
        var current:Int?=null;var saved:Int?=8;var writable=false
        val lease=SourceValueLease({current},{writable},{saved},{saved=it;true})
        assertFalse(lease.claim());assertEquals(8,saved)
        current=110;assertFalse(lease.restore());assertEquals(8,saved)
        writable=true;assertTrue(lease.restore());assertNull(saved)
        val denied=SourceValueLease({8},{fail("must not write without a journal");false},{null},{false})
        assertFalse(denied.claim())
    }
}
