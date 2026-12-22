package com.shilapi.xcertplay.hud
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import org.junit.Assert.*
import org.junit.Test

class KiaVehicleControlsTest {
    @Test fun windowsUseFourDocumentedBitmasksAndDoNotWriteWithoutStationaryRead() {
        for(area in listOf(16,64,256,1024)) {
            val command=KiaVehicleControls.command(Feature.WINDOW,area,5)
            assertEquals(KiaVehicleControls.Status.STATIONARY_REQUIRED,KiaVehicleControls.apply(command,{_,_->null},{_,_,_->fail("No write");false}).status)
            assertEquals(KiaVehicleControls.Status.STATIONARY_REQUIRED,KiaVehicleControls.apply(command,{_,_->1},{_,_,_->fail("No write");false}).status)
            var written:Triple<Int,Int,Int>?=null
            val result=KiaVehicleControls.apply(command,{p,_->if(p==KiaDrivingState.PARKING_BRAKE)1 else 0},{p,a,v->written=Triple(p,a,v);true})
            assertEquals(Triple(591411201,area,5),written);assertEquals(KiaVehicleControls.Status.SENT,result.status)
        }
    }
    @Test fun temperatureConversionIsHalfDegreeAndRejectsWrongZoneAndUnrepresentableNumbers() {
        assertEquals(16,KiaVehicleControls.temperature(1,22.0).value)
        assertEquals(6,KiaVehicleControls.temperature(4,17.0).value)
        assertEquals(26,KiaVehicleControls.temperature(4,27.0).value)
        for(t in listOf(16.5,27.5,22.1,Double.NaN)) rejects { KiaVehicleControls.temperature(1,t) }
        rejects { KiaVehicleControls.temperature(16,22.0) }
    }
    @Test fun wrongWindowAreaUnknownValueAndUnregisteredPropertyHaveNoCommandPath() {
        rejects { KiaVehicleControls.command(Feature.WINDOW,1,5) }
        rejects { KiaVehicleControls.command(Feature.WINDOW,16,1) }
        rejects { KiaVehicleControls.command(Feature.TEMPERATURE,1,220) }
        assertFalse(Feature.entries.any { it.property in setOf(557873154,624961537,624961538,557856771) })
    }
    @Test fun syncSteeringHeatAndSunroofKeepTheirNonBooleanWireValues() {
        assertEquals(listOf(2,1),Feature.SYNC.values)
        assertEquals(listOf(0,1),Feature.STEERING_HEAT.values)
        assertEquals(listOf(1,2),Feature.SUNROOF.values)
        assertEquals(listOf(2,3,4,5),Feature.SEAT_VENTILATION.values)
        assertEquals(listOf(2,6,7,8),Feature.SEAT_HEAT.values)
        assertEquals((2..9).toList(), Feature.FAN.values)
        rejects { KiaVehicleControls.command(Feature.FAN, 0, 1) }
    }
    @Test fun writeFailureDoesNotReadFeedbackAndFeedbackPreservesTheTemperatureZone() {
        val command=KiaVehicleControls.temperature(1,22.5)
        assertEquals(KiaVehicleControls.Status.FAILED,KiaVehicleControls.apply(command,{_,_->fail("No feedback after failure");null},{_,_,_->false}).status)
        val reads=mutableListOf<Pair<Int,Int>>()
        val result=KiaVehicleControls.apply(command,{p,a->reads+=p to a;17},{_,_,_->true})
        assertEquals(listOf(624959489 to 1),reads);assertEquals(17,result.feedback)
    }
    @Test fun autoFeedbackUsesTheBooleanForTheCombinedZone() {
        val command = KiaVehicleControls.command(Feature.AUTO, 0, 1)
        val result = KiaVehicleControls.apply(command, { property, area ->
            assertEquals(0x1520050A, property)
            assertEquals(117, area)
            1
        }, { _, _, _ -> true })
        assertEquals(1, result.feedback)
    }
    @Test fun passengerChangesUseOnlyTheDriverMasterWhileTheMeasuredSyncFlagIsOn() {
        val command = KiaVehicleControls.temperature(4, 23.5)
        for ((sync, area) in listOf(1 to 1, 2 to 4)) {
            val sent = mutableListOf<Triple<Int,Int,Int>>()
            val result = KiaVehicleControls.apply(command, { id, zone ->
                if (id == 557850646 && zone == 0) sync else if (id == 624959489 && zone == 4) 19 else null
            }, { id, zone, raw -> sent += Triple(id,zone,raw); true })
            assertEquals(listOf(Triple(624961539,area,19)), sent)
            assertEquals(19, result.feedback)
        }
    }

    @Test fun noManualFanCommandIfExitingAutoFails() {
        val tx = mutableListOf<Int>()
        val command = KiaVehicleControls.command(Feature.FAN, 0, 7)
        val result = KiaVehicleControls.apply(command, { _, _ -> 1 }, { id, _, _ -> tx += id; false })
        assertEquals(KiaVehicleControls.Status.FAILED, result.status)
        assertEquals(listOf(Feature.AUTO.property), tx)
    }
    private fun rejects(block:()->Unit) { try { block();fail("Expected rejection") } catch(_:IllegalArgumentException){} }
}
