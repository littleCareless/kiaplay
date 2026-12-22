package com.shilapi.xcertplay

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import com.shilapi.xcertplay.host.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * iPhone network relay (P2-2, upstream DiPlay PR #1243): the opt-in lives in Advanced media,
 * defaults off, touches only its own preference, and needs no reconnect to take effect.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "en", manifest = Config.NONE)
class IphoneVideoRelaySettingsTest {
    @Test fun relayDefaultsOffAndOnlyChangesItsOwnPreference() {
        val activity = Robolectric.buildActivity(DiPlayActivity::class.java).get()
        activity.setTheme(android.R.style.Theme_Material_NoActionBar)
        val prefs = activity.getSharedPreferences("xcertplay_airplay", 0)
        prefs.edit().clear().commit()
        assertFalse(AirPlayPersistence.loadVideoUseIphoneNetwork(activity))
        ReflectionHelpers.setField(activity, "settingsSectionFilter", setOf(SettingsSection.ADVANCED_MEDIA))
        val content = LinearLayout(activity)
        ReflectionHelpers.callInstanceMethod<Unit>(activity, "allSettingsSections",
            ReflectionHelpers.ClassParameter.from(LinearLayout::class.java, content))
        val popup = switches(content).singleOrNull {
            it.contentDescription == activity.getString(R.string.settings_video_use_iphone_network)
        }
        assertNotNull("Advanced media must expose the iPhone network relay opt-in", popup)
        assertFalse(popup!!.isChecked)
        val before = prefs.all.toMap()
        popup.isChecked = true
        assertEquals(before + ("video_use_iphone_network" to true), prefs.all)
        assertTrue(AirPlayPersistence.loadVideoUseIphoneNetwork(activity))
        popup.isChecked = false
        assertEquals(before + ("video_use_iphone_network" to false), prefs.all)
        assertFalse("read live for the next video; no reconnect", PendingReconnect.isPending(null))
    }

    @Test fun relayCopyStatesParkedUseMobileDataAndK5Unverified() {
        val activity = Robolectric.buildActivity(DiPlayActivity::class.java).get()
        val description = activity.getString(R.string.settings_video_use_iphone_network_description)
        assertTrue(description, "mobile data" in description)
        assertTrue(description, "Parked use only" in description)
        assertTrue(description, "K5/HUMAX" in description)
        assertTrue(activity.getString(R.string.settings_video_use_iphone_network).endsWith("(experimental)"))
    }

    private fun switches(view: View): List<Switch> = when (view) {
        is Switch -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { switches(view.getChildAt(it)) }
        else -> emptyList()
    }
}
