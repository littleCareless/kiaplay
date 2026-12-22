package com.shilapi.xcertplay.media

/** Bounded hardware-resource retries; no sleeps on the surface-detach worker. */
internal class VideoCodecRecoveryBackoff {
    private var failures = 0
    private var retryAt = Long.MIN_VALUE
    @Synchronized fun failed(nowNs: Long) {
        failures++
        retryAt = if (failures > 5) Long.MAX_VALUE
            else nowNs + (200_000_000L * (1 shl (failures - 1)))
    }
    @Synchronized fun canRetry(nowNs: Long) = nowNs >= retryAt
    @Synchronized fun reset() { failures = 0; retryAt = Long.MIN_VALUE }
}
