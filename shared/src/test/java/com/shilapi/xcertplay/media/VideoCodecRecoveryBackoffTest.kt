package com.shilapi.xcertplay.media

import org.junit.Assert.*
import org.junit.Test

class VideoCodecRecoveryBackoffTest {
    @Test fun retriesAreDelayedAndBoundedUntilExplicitRecovery() {
        val policy = VideoCodecRecoveryBackoff()
        var now = 0L
        for (delay in listOf(200L, 400L, 800L, 1600L, 3200L)) {
            policy.failed(now)
            assertFalse(policy.canRetry(now + delay * 1_000_000 - 1))
            now += delay * 1_000_000
            assertTrue(policy.canRetry(now))
        }
        policy.failed(now)
        assertFalse(policy.canRetry(now + 60_000_000_000L))
        policy.reset()
        assertTrue(policy.canRetry(now))
    }
}
