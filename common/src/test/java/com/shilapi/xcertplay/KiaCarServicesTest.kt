package com.shilapi.xcertplay

import android.content.Intent
import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[29])
class KiaCarServicesTest {
    @Test fun unsupportedPhoneDoesNotBindVehicleServicesAndALateKeyCannotStartSiri() {
        val app=RuntimeEnvironment.getApplication()
        KiaCarServices.stop()
        KiaCarServices.start(app)
        assertTrue(KiaCarServices.report().contains("connected=false"))
        HumaxVoiceKeyReceiver().onReceive(app,Intent("android.intent.action.GLOBAL_BUTTON")
            .putExtra(Intent.EXTRA_KEY_EVENT,KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOICE_ASSIST)))
        assertTrue(HumaxWheelKeys.report().contains("receivers=0"))
        assertTrue(HumaxWheelKeys.report().contains("last=none"))
        assertFalse(HumaxWheelKeys.ownsKey(KeyEvent.KEYCODE_VOICE_ASSIST))
    }
}
