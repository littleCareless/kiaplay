package com.shilapi.xcertplay

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.orchestration.CarPlayStatus
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 33], qualifiers = "en-w1000dp-h700dp-land")
class HumaxUsbHostTest {
    @Test fun receiverIgnoresLegacyWirelessFlagAndWaitsForUsb() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("xcertplay_airplay", 0).edit().putBoolean("wireless_enabled", true).commit()
        withUsbHost { host ->
            assertFalse(ReflectionHelpers.getField<Boolean>(host, "wirelessEnabled"))
            val text = host.javaClass.getDeclaredMethod("connectionInstructions", CarPlayStatus::class.java)
                .apply { isAccessible = true }.invoke(host, null) as String
            assertEquals(host.getString(R.string.settings_usb_waiting_steps), text)
            assertFalse(text.contains("Wi-Fi"))
        }
    }

    @Test fun receiverConnectionMenuHasUsbStepsAndKeepsAuthenticationInAdvanced() = withUsbHost { host ->
        val menu = ReflectionHelpers.callInstanceMethod<View>(host, "buildSettingsMenu")
        val connection = views(menu).single { it.tag == "connection" }
        val advanced = views(menu).single { it.tag == "advanced" }
        val labels = views(connection).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue(host.getString(R.string.home_usb_carplay) in labels)
        assertTrue(host.getString(R.string.settings_usb_waiting_steps) in labels)
        for (id in listOf(R.string.wireless_carplay_2, R.string.wi_fi_session, R.string.hotspot_status,
            R.string.mfi_certificate_signing_target)) assertFalse(host.getString(id) in labels)
        assertTrue(views(advanced).filterIsInstance<TextView>().any {
            it.text.toString().startsWith(host.getString(R.string.mfi_certificate_signing_target))
        })
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }
}
