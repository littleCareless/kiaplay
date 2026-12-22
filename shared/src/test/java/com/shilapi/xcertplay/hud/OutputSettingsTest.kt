package com.shilapi.xcertplay.hud

import android.content.Context
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [29])
class OutputSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @Before fun clear() {
        for (name in listOf("kiaplay_outputs", "diplay_byd_outputs"))
            context.getSharedPreferences(name, 0).edit().clear().commit()
    }
    @After fun reset() = clear()

    @Test fun freshInstallEnablesKiaAndRequiresOtherOutputsToBeSelected() {
        assertTrue(OutputSettings.kiaCluster(context))
        assertFalse(OutputSettings.fceCluster(context))
        assertFalse(OutputSettings.phoneAudioRoute(context))
        assertFalse(OutputSettings.phoneAudioRouteApps(context))
    }

    @Test fun existingSurvivingSwitchesMigrateWithoutVehicleKeys() {
        context.getSharedPreferences("diplay_byd_outputs", 0).edit()
            .putBoolean("kia_cluster_guidance", false)
            .putBoolean("fce_cluster_guidance_experimental", true)
            .putBoolean("phone_audio_route_experimental", true)
            .putBoolean("phone_audio_route_apps_experimental", true)
            .putBoolean("battery_to_iphone", true).commit()
        assertFalse(OutputSettings.kiaCluster(context))
        assertTrue(OutputSettings.fceCluster(context))
        assertTrue(OutputSettings.phoneAudioRoute(context))
        assertTrue(OutputSettings.phoneAudioRouteApps(context))
        assertFalse(context.getSharedPreferences("kiaplay_outputs", 0).contains("battery_to_iphone"))
    }

    @Test fun legacyGlobalOffDoesNotEnableFceDuringMigration() {
        context.getSharedPreferences("diplay_byd_outputs", 0).edit()
            .putBoolean("fce_cluster_guidance_experimental", true)
            .putBoolean("navigation_enabled", false).commit()
        assertFalse(OutputSettings.fceCluster(context))
        assertTrue(OutputSettings.kiaCluster(context))
    }

    @Test fun aNewChoiceIsNotOverwrittenByLegacyPreferences() {
        context.getSharedPreferences("diplay_byd_outputs", 0).edit()
            .putBoolean("phone_audio_route_experimental", true).commit()
        assertTrue(OutputSettings.phoneAudioRoute(context))
        OutputSettings.setPhoneAudioRoute(context, false)
        assertFalse(OutputSettings.phoneAudioRoute(context))
    }
}
