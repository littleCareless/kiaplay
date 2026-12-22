package com.shilapi.xcertplay

import android.view.KeyEvent

/** Foreground learning has priority over session commands, including explicit vendor broadcasts. */
internal object WheelKeyLearning {
    private var owner: Any? = null
    private var listener: ((KeyEvent) -> Boolean)? = null
    private data class PhysicalKey(val device: Int, val code: Int, val scan: Int)
    private data class Captured(val downTime: Long, var throughTime: Long, var released: Boolean)
    private val captured = LinkedHashMap<PhysicalKey, Captured>()

    fun start(owner: Any, listener: (KeyEvent) -> Boolean) {
        this.owner = owner
        this.listener = listener
    }

    fun stop(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        listener = null
        // Keep the captured press: its repeats, release and delayed broadcast copies must not
        // become a Siri command just because saving the assignment closed the listener.
    }

    fun dispatch(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        val key = PhysicalKey(event.deviceId, event.keyCode, event.scanCode)
        val previous = captured[key]
        if (previous != null && previous.downTime == event.downTime &&
            (event.eventTime <= previous.throughTime || (!previous.released &&
                (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0 || event.isLongPress)))) {
            previous.throughTime = maxOf(previous.throughTime, event.eventTime)
            if (event.action == KeyEvent.ACTION_UP) previous.released = true
            return true
        }
        // A new first DOWN may reuse downTime=0 on vendor input paths.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) previous?.released = true
        if (listener?.invoke(event) != true) return false
        captured[key] = Captured(event.downTime, event.eventTime, event.action == KeyEvent.ACTION_UP)
        if (captured.size > 64) captured.remove(captured.keys.first())
        return true
    }

    internal fun reset() {
        owner = null
        listener = null
        captured.clear()
    }
}
