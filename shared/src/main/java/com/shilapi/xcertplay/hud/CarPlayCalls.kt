package com.shilapi.xcertplay.hud

import android.content.Context
import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import com.shilapi.xcertplay.telecom.PhoneAudioRoute

/** Session call state for media-key arbitration and the generic optional phone audio route. */
object CarPlayCalls {
    private val state = CarPlayCallState()
    fun attach(context: Context) = PhoneAudioRoute.attach(context)
    @Synchronized fun current(): CarPlayCallCard? = state.current()
    @Synchronized fun onFrame(frame: Iap2Frame) {
        if (state.accept(frame)) PhoneAudioRoute.carPlayCall(state.current() != null)
    }
    @Synchronized fun end() {
        state.clear()
        PhoneAudioRoute.carPlayCall(false)
    }
}
