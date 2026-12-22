package com.shilapi.xcertplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wheel key health check: fault confirmation, bounded recovery, and the diagnostic line. */
class WheelKeyHealthPolicyTest {
    @Test fun inspectionIsThrottled() {
        val policy = WheelKeyHealthPolicy()
        assertTrue(policy.shouldInspect(0))
        assertFalse(policy.shouldInspect(4_999))
        assertTrue(policy.shouldInspect(5_000))
        assertFalse(policy.shouldInspect(5_001))
    }

    @Test fun aFilterOffOnTwoInspectionsInARowConfirmsTheFault() {
        val policy = WheelKeyHealthPolicy()
        assertFalse(policy.observed(false))
        assertTrue(policy.observed(false))
        // Still off afterwards is the same fault, not a new confirmation.
        assertFalse(policy.observed(false))
    }

    @Test fun healthyAndUnknownBothClearTheFaultCount() {
        val policy = WheelKeyHealthPolicy()
        assertFalse(policy.observed(false))
        assertFalse(policy.observed(null))
        assertFalse(policy.observed(false))
        assertFalse(policy.observed(true))
        assertFalse(policy.observed(false))
        assertTrue(policy.observed(false))
    }

    @Test fun recoveryIsDeferredDuringACallAndAskedAgainAfterwards() {
        val policy = WheelKeyHealthPolicy()
        assertFalse(policy.shouldRequestRecovery(0, recoveryRequired = true, inCall = true, budgetRemaining = 2))
        // The deferred request is not lost, and does not wait out the re-ask interval.
        assertTrue(policy.shouldRequestRecovery(1_000, recoveryRequired = true, inCall = false, budgetRemaining = 2))
    }

    @Test fun anUnansweredRecoveryRequestIsReaskedAfterAnIntervalOnly() {
        val policy = WheelKeyHealthPolicy()
        assertTrue(policy.shouldRequestRecovery(0, recoveryRequired = true, inCall = false, budgetRemaining = 2))
        assertFalse(policy.shouldRequestRecovery(29_999, recoveryRequired = true, inCall = false, budgetRemaining = 2))
        assertTrue(policy.shouldRequestRecovery(30_000, recoveryRequired = true, inCall = false, budgetRemaining = 2))
    }

    @Test fun noRecoveryWithoutAFaultOrWithTheBudgetSpent() {
        val policy = WheelKeyHealthPolicy()
        assertFalse(policy.shouldRequestRecovery(0, recoveryRequired = false, inCall = false, budgetRemaining = 2))
        assertFalse(policy.shouldRequestRecovery(0, recoveryRequired = true, inCall = false, budgetRemaining = 0))
        // Clearing the fault forgets the request, so a later fault asks at once.
        assertTrue(policy.shouldRequestRecovery(1_000, recoveryRequired = true, inCall = false, budgetRemaining = 2))
        assertFalse(policy.shouldRequestRecovery(2_000, recoveryRequired = false, inCall = false, budgetRemaining = 2))
        assertTrue(policy.shouldRequestRecovery(3_000, recoveryRequired = true, inCall = false, budgetRemaining = 2))
    }

    @Test fun theRebindBudgetIsBounded() {
        val budget = WheelKeyRecoveryBudget()
        assertEquals(2, budget.remaining())
        assertTrue(budget.tryConsume())
        assertTrue(budget.tryConsume())
        assertFalse(budget.tryConsume())
        assertEquals(2, budget.used())
        assertEquals(0, budget.remaining())
    }

    @Test fun classificationNamesEachFailureMode() {
        fun classify(wanted: Boolean = true, bound: Boolean = true, filter: Boolean? = true,
            session: Boolean = true, boundAge: Long? = 1_000, lastKeyAge: Long? = 500) =
            classifyWheelKeyHealth(wanted, bound, filter, session, boundAge, lastKeyAge)

        assertEquals(WheelKeyHealthState.NOT_WANTED, classify(wanted = false, bound = false))
        assertEquals(WheelKeyHealthState.SERVICE_NOT_BOUND, classify(bound = false))
        assertEquals(WheelKeyHealthState.KEY_FILTER_OFF, classify(filter = false))
        assertEquals(WheelKeyHealthState.KEY_FILTER_UNKNOWN, classify(filter = null))
        assertEquals(WheelKeyHealthState.HEALTHY, classify())
        // No key yet is only a suspicion once the service has been bound a while, and only
        // with a session in which a press would have meant something.
        assertEquals(WheelKeyHealthState.HEALTHY, classify(lastKeyAge = null))
        assertEquals(WheelKeyHealthState.NO_KEYS_ARRIVED_SUSPECTED,
            classify(lastKeyAge = null, boundAge = 120_000))
        assertEquals(WheelKeyHealthState.NO_KEYS_YET,
            classify(lastKeyAge = null, boundAge = 120_000, session = false))
        // A key that did arrive settles it, however long ago.
        assertEquals(WheelKeyHealthState.HEALTHY, classify(boundAge = 999_999, lastKeyAge = 999_999))
    }

    @Test fun theDiagnosticLineCarriesTheEvidence() {
        val line = wheelKeyHealthLine(
            state = WheelKeyHealthState.KEY_FILTER_OFF,
            filterHealthy = false,
            recoveriesUsed = 1,
            recoveriesRemaining = 1,
            boundAgeMillis = 60_000,
            lastKeyAgeMillis = null,
            learnedRolesAssigned = 2,
        )
        assertEquals(
            "Wheel key health: state=key-filter-off filter=false rebindsUsed=1 rebindsRemaining=1 " +
                "boundAgeMs=60000 lastKeyAgeMs=none learnedRolesAssigned=2 learnedKeysUnseen=true",
            line,
        )
        val healthy = wheelKeyHealthLine(WheelKeyHealthState.HEALTHY, true, 0, 2, 1_000, 10, 2)
        assertTrue(healthy, healthy.contains("state=healthy"))
        assertTrue(healthy, healthy.contains("learnedKeysUnseen=false"))
    }

    @Test fun aVolumePressWhoseLevelDidNotMoveStaysWithTheHeadUnit() {
        // The write was refused or ignored: the head unit keeps the press.
        assertFalse(wheelVolumePressKept(before = 7, target = 8, after = 7, writeSucceeded = true))
        assertFalse(wheelVolumePressKept(before = 7, target = 8, after = 7, writeSucceeded = false))
        // The level moved, onto the target or another step: KiaPlay keeps it, so the head
        // unit does not change it a second time, even when the write threw.
        assertTrue(wheelVolumePressKept(before = 7, target = 8, after = 8, writeSucceeded = true))
        assertTrue(wheelVolumePressKept(before = 7, target = 8, after = 9, writeSucceeded = false))
        // At a limit there is no step to take and the press stays KiaPlay's.
        assertTrue(wheelVolumePressKept(before = 15, target = 15, after = 15, writeSucceeded = true))
        assertFalse(wheelVolumePressKept(before = 15, target = 15, after = 15, writeSucceeded = false))
        // An unreadable readback falls back to the write itself.
        assertTrue(wheelVolumePressKept(before = 7, target = 8, after = null, writeSucceeded = true))
        assertFalse(wheelVolumePressKept(before = 7, target = 8, after = null, writeSucceeded = false))
    }
}
