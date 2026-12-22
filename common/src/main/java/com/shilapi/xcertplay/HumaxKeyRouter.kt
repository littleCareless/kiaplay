package com.shilapi.xcertplay

/** Firmware-specific codes are isolated here; 166/167 are NOT generic Android media keys. */
internal class HumaxKeyRouter {
    enum class Action { SIRI, NEXT, PREVIOUS, PLAY_PAUSE, ANSWER_OR_DIAL, END }
    data class Input(val key: Int, val down: Boolean, val downTime: Long, val eventTime: Long,
        val repeat: Int = 0, val longPress: Boolean = false, val canceled: Boolean = false,
        val device: Int = 0)
    private data class Press(val at: Long, var fired: Boolean = false)
    private val presses = HashMap<Pair<Int, Int>, Press>()
    private val completed = HashMap<Pair<Int, Int>, Long>()
    fun reset() { presses.clear(); completed.clear() }
    fun accept(e: Input): Action? {
        val action = when (e.key) {
            231 -> Action.SIRI
            274, 87 -> Action.NEXT
            275, 88 -> Action.PREVIOUS
            166, 167, 85 -> Action.PLAY_PAUSE
            5 -> Action.ANSWER_OR_DIAL
            6 -> Action.END
            else -> return null // volume, mode, power, mute and home remain car-owned
        }
        val key = e.device to e.key
        // The explicit broadcast can arrive after the foreground/accessibility copy has finished.
        // Fence completed event timestamps, not downTime: some vendor injectors use downTime=0.
        if (e.canceled) {
            presses.remove(key)
            completed[key] = maxOf(completed[key] ?: Long.MIN_VALUE, e.eventTime)
            return null
        }
        if (e.eventTime <= (completed[key] ?: Long.MIN_VALUE)) return null
        if (e.down) {
            val old = presses[key]
            // A synthetic long DOWN keeps the original downTime. Never reset on repeat.
            val press = if (old == null || old.at != e.downTime) {
                if (e.repeat > 0 && !e.longPress) return null
                Press(e.downTime).also { presses[key] = it }
            } else old
            if (press.fired) return null
            if (action == Action.SIRI && !e.longPress) return null
            press.fired = true
            return action
        }
        val press = presses.remove(key) ?: return null // orphan/repeated UP must not fire
        if (press.at != e.downTime || e.eventTime < press.at) return null
        completed[key] = e.eventTime
        if (press.fired) return null
        return if (action == Action.SIRI) action else null
    }
}
