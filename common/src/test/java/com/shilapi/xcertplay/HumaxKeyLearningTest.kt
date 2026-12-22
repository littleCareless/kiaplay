package com.shilapi.xcertplay

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.CarPlayCalls
import com.shilapi.xcertplay.orchestration.CarPlayController
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

/** Uses the real assignment button and receiver; the vehicle's broadcast sender is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 33], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class HumaxKeyLearningTest {
    private lateinit var settings: DiPlayActivity
    private lateinit var phone: CarPlayController
    private val saved = mutableMapOf<String, Any?>()
    private fun field(name: String) = HumaxWheelKeys::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Before fun setup() {
        WheelKeyLearning.reset()
        CarPlayCalls.end()
        settings = Robolectric.buildActivity(DiPlayActivity::class.java).get()
        settings.setTheme(android.R.style.Theme_Material_NoActionBar)
        settings.getSharedPreferences("diplay_wheel_map_zoom", Context.MODE_PRIVATE).edit().clear().commit()
        settings.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE).edit().clear().commit()
        WheelZoomSettings.setSiriKey(settings, true)
        for (name in listOf("context", "controller", "enabled")) saved[name] = field(name).get(null)
        phone = mock(CarPlayController::class.java)
        `when`(phone.activeAirPlaySessionToken()).thenReturn(Any())
        `when`(phone.requestSiri()).thenReturn(true)
        field("context").set(null, settings.applicationContext)
        field("controller").set(null, phone)
        field("enabled").set(null, setOf(HumaxVoiceKeyReceiver::class.java))
        (field("router").get(null) as HumaxKeyRouter).reset()
    }

    @After fun cleanup() {
        settings.javaClass.getDeclaredMethod("cancelKeyLearning").apply { isAccessible = true }.invoke(settings)
        (settings.javaClass.getDeclaredField("handler").apply { isAccessible = true }.get(settings) as Handler)
            .removeCallbacksAndMessages(null)
        WheelKeyLearning.reset()
        (field("router").get(null) as HumaxKeyRouter).reset()
        saved.forEach { (name, value) -> field(name).set(null, value) }
        CarPlayCalls.end()
    }

    @Test fun broadcastLearnsWithoutAnIphoneAccessibilityOrInitializedHumaxSession() {
        field("context").set(null, null)
        field("controller").set(null, null)
        field("enabled").set(null, emptySet<Class<*>>())
        val button = assignButton().apply { performClick() }
        broadcast(event(true))
        broadcast(event(false))
        assertLearnt(button)
        verify(phone, never()).requestSiri()
    }

    @Test fun activeSessionLearnsInsteadOfOpeningSiriAndKeepsAllCopiesOfTheLearningPress() {
        val button = assignButton().apply { performClick() }
        broadcast(event(true))
        broadcast(event(true, repeat = 1, long = true))
        broadcast(event(false))
        // Firmware can deliver a complete broadcast after an accessibility/window copy finishes.
        broadcast(event(true)); broadcast(event(false))
        assertLearnt(button)
        verify(phone, never()).requestSiri()
        // The next physical press is a command again, even when vendor downTime is always zero.
        broadcast(event(true, at = 3000)); broadcast(event(false, at = 3000))
        verify(phone, times(1)).requestSiri()
    }

    @Test fun accessibilityLearnsBeforeHumaxRuntimeRoutingEvenWithAnActiveSession() {
        val button = assignButton().apply { performClick() }
        val service = Robolectric.buildService(WheelKeyService::class.java).get()
        val callback = WheelKeyService::class.java.getDeclaredMethod("onKeyEvent", KeyEvent::class.java)
            .apply { isAccessible = true }
        assertTrue(callback.invoke(service, event(true)) as Boolean)
        broadcast(event(true))
        assertTrue(callback.invoke(service, event(false)) as Boolean)
        broadcast(event(false))
        assertLearnt(button)
        verify(phone, never()).requestSiri()
    }

    @Test fun reopeningLearningDoesNotAssignADelayedCopyOfThePreviousPress() {
        assignButton().apply { performClick() }
        broadcast(event(true)); broadcast(event(false))
        val again = assignButton().apply { performClick() }
        val waiting = again.text.toString()
        broadcast(event(true)); broadcast(event(false))
        assertEquals(waiting, again.text.toString())
        broadcast(event(true, at = 3000)); broadcast(event(false, at = 3000))
        assertLearnt(again)
        verify(phone, never()).requestSiri()
    }

    @Test fun timeoutAndMissingKeyEventDoNotAssignAnything() {
        field("controller").set(null, null)
        val original = WheelZoomSettings.key(settings, WheelZoomSettings.Role.SIRI)
        val button = assignButton()
        val label = button.text.toString()
        button.performClick()
        HumaxVoiceKeyReceiver().onReceive(settings, Intent("android.intent.action.GLOBAL_BUTTON"))
        assertEquals(original, WheelZoomSettings.key(settings, WheelZoomSettings.Role.SIRI))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WheelKeyService.LEARNING_TIMEOUT_MILLIS))
        broadcast(event(true)); broadcast(event(false))
        assertEquals(original, WheelZoomSettings.key(settings, WheelZoomSettings.Role.SIRI))
        assertEquals(label, button.text.toString())
    }

    private fun assertLearnt(button: Button) {
        val key = WheelKey.of(event(true))
        assertEquals(key, WheelZoomSettings.key(settings, WheelZoomSettings.Role.SIRI))
        assertEquals(settings.getString(R.string.wheel_key_assign,
            settings.getString(R.string.wheel_key_role_siri), key.toString()), button.text.toString())
    }

    private fun assignButton(): Button {
        val controls = LinearLayout(settings)
        settings.javaClass.getDeclaredMethod("wheelKeysSettings", LinearLayout::class.java)
            .apply { isAccessible = true }.invoke(settings, controls)
        val text = settings.getString(R.string.wheel_key_assign, settings.getString(R.string.wheel_key_role_siri),
            WheelZoomSettings.key(settings, WheelZoomSettings.Role.SIRI)?.toString() ?: settings.getString(R.string.wheel_key_none))
        return views(controls).filterIsInstance<Button>().single { it.text.toString() == text }
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun broadcast(event: KeyEvent) = HumaxVoiceKeyReceiver().onReceive(settings,
        Intent("android.intent.action.GLOBAL_BUTTON").putExtra(Intent.EXTRA_KEY_EVENT, event))

    private fun event(down: Boolean, at: Long = 1000, repeat: Int = 0, long: Boolean = false) =
        KeyEvent(0, at + if (long) 500 else if (down) 0 else 800,
            if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, 231, repeat, 0, 7, 0,
            if (long) KeyEvent.FLAG_LONG_PRESS else 0)
}
