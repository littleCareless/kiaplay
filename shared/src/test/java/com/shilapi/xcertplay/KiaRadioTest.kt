package com.shilapi.xcertplay

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class KiaRadioTest {
    private val context = CaptureContext(RuntimeEnvironment.getApplication())
    private val receiver = ComponentName("com.humaxdigital.automotive.radio",
        "com.humaxdigital.automotive.radio.receiver.VrBroadcastReceiver")

    private class CaptureContext(base: Context) : ContextWrapper(base) {
        var lastBroadcast: Intent? = null
        var lastActivity: Intent? = null
        var missingActivity = false
        var denyBroadcast = false
        override fun sendBroadcast(intent: Intent) {
            if (denyBroadcast) throw SecurityException()
            lastBroadcast = intent
        }
        override fun startActivity(intent: Intent) {
            if (missingActivity) throw ActivityNotFoundException()
            lastActivity = intent
        }
    }

    private fun install(exported: Boolean = true, permission: String? = null) {
        val pm = shadowOf(context.packageManager)
        val info = pm.addReceiverIfNotPresent(receiver)
        info.exported = exported
        info.enabled = true
        info.applicationInfo.enabled = true
        info.permission = permission
        pm.addOrUpdateReceiver(info)
    }

    @Test fun unavailableReceiversDoNotAcceptCommands() {
        assertFalse(KiaRadio.available(context))
        install(exported = false)
        assertFalse(KiaRadio.seek(context, true))
        install(permission = "vendor.permission.SIGNATURE_ONLY")
        assertFalse(KiaRadio.available(context))
        install()
        assertTrue(KiaRadio.available(context))
        context.packageManager.setComponentEnabledSetting(receiver, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        assertFalse(KiaRadio.select(context, KiaRadio.Band.AM))
        assertNull(context.lastBroadcast)
    }

    @Test fun tuningUsesTheStockExplicitReceiverAndLocaleIndependentUnits() {
        install()
        for (band in KiaRadio.Band.values()) {
            for (frequency in band.minKHz..band.maxKHz step band.stepKHz) {
                assertTrue(KiaRadio.tune(context, band, frequency))
                val intent = context.lastBroadcast!!
                assertEquals(receiver, intent.component)
                assertNull(intent.action)
                assertFalse(intent.getBooleanExtra("change_option", true))
                assertEquals("OPEN_${band.name}_CHANNEL", intent.getStringExtra("action"))
                val wire = intent.getStringExtra("channel")!!
                // Mirror the stock receiver's Float-to-int conversion at EVERY legal FM frequency.
                val decoded = if (band == KiaRadio.Band.FM) (wire.toFloat() * 1000f).toInt() else wire.toInt()
                assertEquals(frequency, decoded)
            }
            context.lastBroadcast = null
            for (invalid in listOf(band.minKHz - 1, band.minKHz + 1, band.maxKHz + 1, Int.MIN_VALUE)) {
                assertFalse(KiaRadio.tune(context, band, invalid))
            }
            assertNull(context.lastBroadcast)
        }
    }

    @Test fun bandSelectionAndSeekHaveNoChannelOrForegroundSwitch() {
        install()
        fun verify(command: String) {
            val intent = context.lastBroadcast!!
            assertEquals(receiver, intent.component)
            assertNull(intent.action)
            assertFalse(intent.hasExtra("channel"))
            assertFalse(intent.getBooleanExtra("change_option", true))
            assertEquals(command, intent.getStringExtra("action"))
        }
        assertTrue(KiaRadio.select(context, KiaRadio.Band.FM))
        verify("OPEN_FM")
        assertTrue(KiaRadio.select(context, KiaRadio.Band.AM))
        verify("OPEN_AM")
        assertTrue(KiaRadio.seek(context, true))
        verify("NEXT_RADIO")
        assertTrue(KiaRadio.seek(context, false))
        verify("PRE_RADIO")
        context.denyBroadcast = true
        assertFalse(KiaRadio.seek(context, true))
    }

    @Test fun openStartsTheStockLauncherActivityAndHandlesItsAbsence() {
        assertTrue(KiaRadio.open(context))
        assertEquals("com.humaxdigital.dn8c.ACTION_RADIO", context.lastActivity!!.action)
        assertEquals(ComponentName(receiver.packageName, "${receiver.packageName}.ui.main.MainActivity"),
            context.lastActivity!!.component)
        assertTrue(context.lastActivity!!.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        context.missingActivity = true
        assertFalse(KiaRadio.open(context))
    }

    @Test fun activeBandRequiresTheRealFocusFlagAndKnownMediaMode() {
        val resolver = context.contentResolver
        val focus = "android.extension.car.RADIO_HAS_AUDIO_FOCUS"
        val mode = "android.extension.car.LAST_MEDIA_MODE"
        assertNull(KiaRadio.hasAudioFocus(context))
        Settings.Global.putInt(resolver, mode, 1)
        assertNull(KiaRadio.activeBand(context))
        Settings.Global.putInt(resolver, focus, 1)
        assertEquals(KiaRadio.Band.FM, KiaRadio.activeBand(context))
        Settings.Global.putInt(resolver, mode, 2)
        assertEquals(KiaRadio.Band.FM, KiaRadio.activeBand(context))
        Settings.Global.putInt(resolver, mode, 3)
        assertEquals(KiaRadio.Band.AM, KiaRadio.activeBand(context))
        Settings.Global.putInt(resolver, mode, 4)
        assertNull(KiaRadio.activeBand(context))
        Settings.Global.putInt(resolver, focus, 0)
        Settings.Global.putInt(resolver, mode, 3)
        assertEquals(false, KiaRadio.hasAudioFocus(context))
        assertNull(KiaRadio.activeBand(context))
    }
}
