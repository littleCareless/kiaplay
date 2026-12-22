package com.shilapi.xcertplay

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import com.shilapi.xcertplay.orchestration.CarPlayController
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.ExecutorService

/** Android input + explicit receiver through the real routing entry points; only the phone is mocked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class HumaxKeyDeliveryTest {
    private lateinit var app: Context
    private lateinit var phone: CarPlayController
    private val saved = mutableMapOf<String, Any?>()
    private fun field(name: String) = HumaxWheelKeys::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun event(down: Boolean, long: Boolean = false) = KeyEvent(1000, if (long) 1800 else if (down) 1000 else 1900,
        if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,231,if (long) 1 else 0,0,7,0,
        if (long) KeyEvent.FLAG_LONG_PRESS else 0)

    @Before fun prepareVehicleSession() {
        app = RuntimeEnvironment.getApplication()
        for (name in listOf("context","controller","enabled","lastEvent","broadcasts","inactiveBroadcasts","malformedBroadcasts"))
            saved[name] = field(name).get(null)
        phone = mock(CarPlayController::class.java)
        `when`(phone.activeAirPlaySessionToken()).thenReturn(Any())
        `when`(phone.requestSiri()).thenReturn(true)
        field("context").set(null,app)
        field("controller").set(null,phone)
        field("enabled").set(null,setOf(HumaxVoiceKeyReceiver::class.java))
        (field("router").get(null) as HumaxKeyRouter).reset()
    }

    @After fun restore() {
        (field("router").get(null) as HumaxKeyRouter).reset()
        for ((name,value) in saved) field(name).set(null,value)
    }

    private fun broadcast(key: KeyEvent) = HumaxVoiceKeyReceiver().onReceive(app,
        Intent("android.intent.action.GLOBAL_BUTTON").putExtra(Intent.EXTRA_KEY_EVENT,key))

    @Test fun explicitShortAndSyntheticLongPressesActuallyRequestSiriOnce() {
        broadcast(event(true))
        broadcast(event(true,long=true))
        broadcast(event(true,long=true))
        broadcast(event(false))
        verify(phone,times(1)).requestSiri()
        assertTrue(HumaxWheelKeys.report().contains("source=broadcast key=231 action=SIRI sent=true"))
    }

    @Test fun foregroundFallbackReallyForwardsTheKeyInsteadOfBlindlySwallowingIt() {
        val host = Robolectric.buildActivity(CarPlayHostActivity::class.java).get()
        try {
            assertTrue(host.dispatchKeyEvent(event(true)))
            assertTrue(host.dispatchKeyEvent(event(false)))
            // A complete, delayed explicit broadcast is a second copy of the same physical press.
            broadcast(event(true));broadcast(event(false))
            verify(phone,times(1)).requestSiri()
        } finally {
            for (name in listOf("teardownExecutor","airPlayCommandExecutor"))
                (host.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(host) as ExecutorService).shutdownNow()
        }
    }

    @Test fun accessibilityAndBroadcastCopiesShareOneSiriAction() {
        val service = Robolectric.buildService(WheelKeyService::class.java).get()
        val callback = WheelKeyService::class.java.getDeclaredMethod("onKeyEvent",KeyEvent::class.java)
            .apply { isAccessible = true }
        assertTrue(callback.invoke(service,event(true)) as Boolean)
        broadcast(event(true))
        assertTrue(callback.invoke(service,event(false)) as Boolean)
        broadcast(event(false))
        verify(phone,times(1)).requestSiri()
    }

    @Test fun aDeliveredKeyWithoutAnActiveSessionNeverStartsThePhoneAssistant() {
        `when`(phone.activeAirPlaySessionToken()).thenReturn(null)
        broadcast(event(true));broadcast(event(false))
        assertFalse(HumaxWheelKeys.handleKeyEvent(event(true),"activity"))
        verify(phone,never()).requestSiri()
    }
}
