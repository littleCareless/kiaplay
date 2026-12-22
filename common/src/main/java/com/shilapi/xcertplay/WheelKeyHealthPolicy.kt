package com.shilapi.xcertplay

/**
 * Health of the steering-wheel key path, as pure logic so it is unit-tested without Android.
 *
 * The failure modes this covers, and what each one may trigger:
 * - The accessibility service is wanted but never bound: the existing bounded ADB restore owns
 *   that; here it is only classified for the diagnostic report.
 * - The service is bound but Android dropped its key-event filter, so presses stop arriving:
 *   confirmed only after two inspections in a row read the filter as off (an unreadable state
 *   clears the count, so an IPC or lifecycle gap is never taken for a fault), then one rebind
 *   may be asked for, outside a call, at most [WheelKeyRecoveryBudget.LIMIT] times per process.
 *   A rebind makes a new service object, so the budget outlives the object that spent it.
 * - No key has arrived although the service is bound and a session is active, or a learned key
 *   has never been seen: diagnostic suspicion only. A driver who simply has not pressed a key
 *   looks the same, so absence of presses never triggers a recovery.
 * - A call is active: recovery is deferred, never dropped; it is asked for again afterwards.
 */
internal class WheelKeyHealthPolicy {
    private var nextInspectionMillis = 0L
    private var consecutiveFailures = 0
    private var lastRecoveryRequestMillis: Long? = null

    /** Low-frequency inspection; the eligibility poll that drives this runs far more often. */
    fun shouldInspect(nowMillis: Long): Boolean {
        if (nowMillis < nextInspectionMillis) return false
        nextInspectionMillis = nowMillis + INSPECTION_INTERVAL_MILLIS
        return true
    }

    /**
     * One inspection result: true when the filter was off on two inspections in a row and a
     * recovery may be considered. Healthy and unknown both clear the count.
     */
    fun observed(filterHealthy: Boolean?): Boolean {
        if (filterHealthy != false) {
            consecutiveFailures = 0
            return false
        }
        consecutiveFailures++
        return consecutiveFailures == FAILURES_TO_CONFIRM
    }

    /**
     * Whether to ask for the rebind now. A call defers the request and forgets that it was
     * asked, so it is asked again when the call ends; a request that produced no rebind (the
     * restore was already running, or adb was unreachable) is re-asked after an interval
     * instead of being lost. Spending the budget is the caller's job, at the moment the
     * service is actually taken down.
     */
    fun shouldRequestRecovery(nowMillis: Long, recoveryRequired: Boolean, inCall: Boolean,
        budgetRemaining: Int): Boolean {
        if (!recoveryRequired || budgetRemaining <= 0) {
            lastRecoveryRequestMillis = null
            return false
        }
        if (inCall) {
            lastRecoveryRequestMillis = null
            return false
        }
        val last = lastRecoveryRequestMillis
        if (last != null && nowMillis - last < RECOVERY_REASK_MILLIS) return false
        lastRecoveryRequestMillis = nowMillis
        return true
    }

    /** The fault cleared; a later fault asks for recovery at once, not after an old interval. */
    fun recoveryCleared() {
        lastRecoveryRequestMillis = null
    }

    companion object {
        const val INSPECTION_INTERVAL_MILLIS = 5_000L
        const val FAILURES_TO_CONFIRM = 2
        const val RECOVERY_REASK_MILLIS = 30_000L
        /** Bound this long with a session and still no key: worth naming in the report. */
        const val NO_KEYS_SUSPECT_MILLIS = 120_000L
    }
}

/** How many filter-off rebinds one process may spend; see [WheelKeyHealthPolicy]. */
internal class WheelKeyRecoveryBudget(private val limit: Int = LIMIT) {
    private var used = 0

    @Synchronized fun remaining(): Int = (limit - used).coerceAtLeast(0)

    @Synchronized fun used(): Int = used

    /** True when a rebind was spent; false once the limit is reached. */
    @Synchronized fun tryConsume(): Boolean {
        if (used >= limit) return false
        used++
        return true
    }

    companion object {
        const val LIMIT = 2
        /** Process-wide: each rebind replaces the service object that asked for it. */
        val processWide = WheelKeyRecoveryBudget()
    }
}

/** The classified state of the wheel key path for the diagnostic report. */
internal enum class WheelKeyHealthState {
    NOT_WANTED,
    SERVICE_NOT_BOUND,
    KEY_FILTER_OFF,
    KEY_FILTER_UNKNOWN,
    NO_KEYS_ARRIVED_SUSPECTED,
    NO_KEYS_YET,
    HEALTHY,
}

internal fun classifyWheelKeyHealth(
    wanted: Boolean,
    bound: Boolean,
    filterHealthy: Boolean?,
    sessionActive: Boolean,
    boundAgeMillis: Long?,
    lastKeyAgeMillis: Long?,
): WheelKeyHealthState = when {
    !wanted -> WheelKeyHealthState.NOT_WANTED
    !bound -> WheelKeyHealthState.SERVICE_NOT_BOUND
    filterHealthy == false -> WheelKeyHealthState.KEY_FILTER_OFF
    filterHealthy == null -> WheelKeyHealthState.KEY_FILTER_UNKNOWN
    lastKeyAgeMillis == null && boundAgeMillis != null &&
        boundAgeMillis >= WheelKeyHealthPolicy.NO_KEYS_SUSPECT_MILLIS ->
        if (sessionActive) WheelKeyHealthState.NO_KEYS_ARRIVED_SUSPECTED
        else WheelKeyHealthState.NO_KEYS_YET
    else -> WheelKeyHealthState.HEALTHY
}

/**
 * One diagnostic line. [learnedRolesAssigned] with no key ever seen cannot tell a stale
 * learned mapping (the head unit renamed its input device) from a key nobody pressed, so it
 * is reported as unseen and never acted on.
 */
internal fun wheelKeyHealthLine(
    state: WheelKeyHealthState,
    filterHealthy: Boolean?,
    recoveriesUsed: Int,
    recoveriesRemaining: Int,
    boundAgeMillis: Long?,
    lastKeyAgeMillis: Long?,
    learnedRolesAssigned: Int,
): String = "Wheel key health: state=${state.name.lowercase().replace('_', '-')} " +
    "filter=${filterHealthy ?: "unknown"} " +
    "rebindsUsed=$recoveriesUsed rebindsRemaining=$recoveriesRemaining " +
    "boundAgeMs=${boundAgeMillis ?: "none"} lastKeyAgeMs=${lastKeyAgeMillis ?: "none"} " +
    "learnedRolesAssigned=$learnedRolesAssigned " +
    "learnedKeysUnseen=${learnedRolesAssigned > 0 && lastKeyAgeMillis == null}"

/**
 * Whether a navigation-volume press stays with KiaPlay after the write was tried. The level
 * after the write decides, not whether the write threw: a level that moved (even onto another
 * step) must not be changed a second time by the head unit, and a level that did not move
 * leaves the press with the head unit, so a firmware that refuses the write still has volume
 * keys while guidance speaks. At a limit there is no step to take and the press stays
 * KiaPlay's. An unreadable readback falls back to whether the write itself succeeded.
 */
internal fun wheelVolumePressKept(before: Int, target: Int, after: Int?, writeSucceeded: Boolean): Boolean =
    when {
        after == null -> writeSucceeded
        after != before -> true
        else -> writeSucceeded && target == before
    }
