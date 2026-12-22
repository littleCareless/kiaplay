package com.shilapi.xcertplay.hud

/** Called serially by the bridge. A keepalive rewrites guidance without emitting navigation-off. */
internal class KiaClusterPush(private val output: KiaClusterOutput) {
    private var ticksSinceSend = 0
    private var pendingClearTicks = 0
    private var keepalives = 0L
    private var clears = 0L
    private var clearRetries = 0L

    fun publish(guidance: KiaClusterGuidance, current: () -> Boolean = { true }): Boolean {
        pendingClearTicks = 0 // A new route owns the display; old clear retries must never erase it.
        val wasActive = output.active
        return output.update(guidance, current = current).also {
            if (!wasActive && output.active) ticksSinceSend = 0
        }
    }

    fun tick(guidance: KiaClusterGuidance?, current: () -> Boolean = { true }) {
        if (guidance != null) {
            pendingClearTicks = 0
            val force = ++ticksSinceSend >= KEEPALIVE_TICKS
            val wrote = output.update(guidance, force, current)
            if (force) {
                ticksSinceSend = 0
                if (wrote) keepalives++
            }
        } else if (output.active) {
            stop()
        } else if (pendingClearTicks > 0) {
            pendingClearTicks--
            if (output.cleanupPending) {
                output.retryCleanup()
                clearRetries++
            }
            if (!output.cleanupPending) pendingClearTicks = 0
            if (pendingClearTicks == 0) output.expireCleanup()
        }
    }

    fun stop(): Boolean {
        val stopped = output.stop()
        if (stopped) {
            ticksSinceSend = 0
            pendingClearTicks = if (output.cleanupPending) CLEAR_RETRY_TICKS else 0
            clears++
        }
        return stopped
    }

    fun report(): String = "Kia cluster push: active=${output.active} keepalives=$keepalives " +
        "clears=$clears clearRetries=$clearRetries pendingClearTicks=$pendingClearTicks"

    companion object {
        private const val KEEPALIVE_TICKS = 5
        private const val CLEAR_RETRY_TICKS = 3

        // Application policy, not firmware constants: allow sparse updates and brief reroutes.
        // Explicit NoRouteSet/Arrived still end immediately; a dead source expires after two minutes.
        fun route(nanoTime: () -> Long = System::nanoTime) = HudRouteState(nanoTime,
            staleRouteNs = 120_000_000_000L, emptyListHideNs = 8_000_000_000L)
    }
}
