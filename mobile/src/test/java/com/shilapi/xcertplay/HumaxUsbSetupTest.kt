package com.shilapi.xcertplay

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.orchestration.MfiTarget
import com.shilapi.xcertplay.setup.SetupGuide
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers

/** Exercises the real mobile resource overlay, rather than assuming the generic library defaults. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 33], qualifiers = "en-w1000dp-h700dp-land")
@LooperMode(LooperMode.Mode.PAUSED)
class HumaxUsbSetupTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private var activity: ActivityController<DiPlayActivity>? = null
    private val prefs get() = app.getSharedPreferences("diplay", 0)
    private val transport get() = app.getSharedPreferences("xcertplay_airplay", 0)
    private val screen get() = requireNotNull(activity).get()

    @Before fun reset() {
        prefs.edit().clear().putBoolean("notification_asked", true).commit()
        transport.edit().clear().commit()
        AirPlayPersistence.saveMfiTarget(app, MfiTarget.USB_CH341)
    }

    @After fun cleanup() {
        activity?.pause()?.stop()?.destroy()
        prefs.edit().clear().commit()
        transport.edit().clear().commit()
    }

    @Test fun freshMobileDefaultsToUsbAndAutomaticConnectionWithoutBluetoothPairing() {
        assertTrue(SetupGuide.usbFirst(app))
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
        assertEquals("USB", preference("defaultConnectionMode").toString())
        assertEquals(true, preference("autoConnect"))
        assertEquals(false, preference("connectOnPhoneBluetooth"))
    }

    @Test fun freshLaunchShowsUsbFirstWithSecondaryNetworkEntries() {
        open()
        assertTrue(labels().contains(screen.getString(R.string.settings_usb_setup_title)))
        assertTrue(buttons().any { it.text == screen.getString(R.string.settings_usb_setup_use_default) })
        assertNoWirelessSelectors()
    }

    @Test fun nextFromConnectionSelectsUsbAndShowsCableAuthorizationInsteadOfPairing() {
        transport.edit().putBoolean("wireless_enabled", true).commit()
        prefs.edit().putString("default_connection_mode", "wireless").commit()
        open("setup")
        click(R.string.setup_next)
        assertUsbSaved()
        assertTrue(labels().contains(screen.getString(R.string.settings_usb_setup_iphone_title)))
        assertTrue(buttons().any { it.text == screen.getString(R.string.connect_with_usb) })
        assertNoWirelessSelectors()
    }

    @Test fun cableStepCanStartWithoutASavedBluetoothPhoneOrHotspotCredentials() {
        open("setup")
        step(SetupGuide.STEP_IPHONE)
        click(R.string.connect_with_usb)
        assertUsbProjectionStarted()
    }

    @Test fun doneConnectButtonUsesUsbEvenAfterALegacyWirelessSelection() {
        open("setup")
        step(SetupGuide.STEP_DONE)
        transport.edit().putBoolean("wireless_enabled", true).commit()
        prefs.edit().putString("default_connection_mode", "wireless").commit()
        click(R.string.connect_with_usb)
        assertUsbProjectionStarted()
        assertTrue(SetupGuide.seen(app))
    }

    @Test fun idleHomeUsesUsbTitleAndPrimaryButton() {
        open("home")
        assertTrue(labels().contains(screen.getString(R.string.home_usb_carplay)))
        assertNoWirelessSelectors()
        click(R.string.connect_with_usb)
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
        assertEquals(CarPlayHostActivity::class.java.name, shadowOf(screen).nextStartedActivity?.component?.className)
    }

    @Test fun connectionSettingsUseTheSameCableAndAuthorizationPath() {
        open("connection")
        assertTrue(labels().contains(screen.getString(R.string.settings_usb_setup_title)))
        assertTrue(labels().contains(screen.getString(R.string.settings_usb_setup_iphone_title)))
        assertNoWirelessSelectors()
    }

    @Test fun legacyWirelessChoicesCannotOverrideUsbUntilExplicitConnection() {
        prefs.edit().putString("default_connection_mode", "wireless").putBoolean("auto_connect", false).commit()
        transport.edit().putBoolean("wireless_enabled", true).commit()
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
        assertEquals("USB", preference("defaultConnectionMode").toString())
        assertEquals(false, preference("autoConnect"))
        open("setup")
        click(R.string.settings_usb_setup_use_default)
        assertUsbSaved()
        assertFalse(prefs.getBoolean("auto_connect", true))
    }

    @Test fun skippingEveryGuideStepStillLeadsToUsbHomeAndUsbConnection() {
        for (guideStep in 0..1) {
            transport.edit().putBoolean("wireless_enabled", true).commit()
            prefs.edit().putString("default_connection_mode", "wireless").commit()
            open("setup")
            step(guideStep)
            click(R.string.later)
            assertUsbSaved()
            assertTrue(labels().contains(screen.getString(R.string.home_usb_carplay)))
            assertNoWirelessSelectors()
            click(R.string.connect_with_usb)
            assertUsbProjectionStarted()
            activity?.pause()?.stop()?.destroy()
            activity = null
        }
    }

    @Test fun guideHasThreeUsbStepsAndNoExtraWirelessOrFeatureStep() {
        open("setup")
        assertTrue(labels().contains(screen.getString(R.string.setup_step_of, 1, 3)))
        click(R.string.setup_next)
        assertTrue(labels().contains(screen.getString(R.string.setup_step_of, 2, 3)))
        click(R.string.setup_next)
        assertTrue(labels().contains(screen.getString(R.string.setup_step_of, 3, 3)))
        assertTrue(labels().contains(screen.getString(R.string.setup_done_title)))
        assertFalse(buttons().any { it.text == screen.getString(R.string.setup_next) })
    }

    @Test fun obsoleteWifiFailureDoesNotCoverUsbHome() {
        app.getSharedPreferences("diplay_last_problem", 0).edit()
            .putString("problem", "startup:WIFI_DIRECT_BESIDE_HOTSPOT")
            .putLong("at", System.currentTimeMillis()).commit()
        open("home")
        assertFalse(labels().any { it.contains(screen.getString(R.string.wifi_direct_refused_beside_hotspot)) })
        assertEquals("startup:WIFI_DIRECT_BESIDE_HOTSPOT",
            app.getSharedPreferences("diplay_last_problem", 0).getString("problem", null))
    }

    @Test fun secondaryEntriesFollowUsbOnHomeAndGuide() {
        for (page in listOf("home", "setup", "connection")) {
            open(page)
            val titles = buttons().map { it.text.toString() }
            val usb = if (page == "home") R.string.connect_with_usb else R.string.settings_usb_setup_use_default
            assertTrue(titles.indexOf(screen.getString(usb)) < titles.indexOf(screen.getString(R.string.settings_usb_network_title)))
            assertTrue(titles.indexOf(screen.getString(R.string.settings_usb_network_title)) <
                titles.indexOf(screen.getString(R.string.settings_kia_hotspot_title)))
            assertNoWirelessSelectors()
            activity?.pause()?.stop()?.destroy()
            activity = null
        }
    }

    @Test fun explicitNetworkConnectionEnablesWirelessButLeavesUsbAsLaunchDefault() {
        open("home")
        click(R.string.settings_usb_network_title)
        assertEquals("wireless-setup", ReflectionHelpers.getField<String>(screen, "page"))
        assertTrue(labels().contains(screen.getString(R.string.settings_usb_network_description)))
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
        shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT)
        prefs.edit().putString("phone_address", "00:11:22:33:44:55").commit()
        AirPlayPersistence.saveExistingWifiCredentials(app, "test-network", "test-password")
        click(R.string.connect_phone)
        assertTrue(AirPlayPersistence.loadWirelessEnabled(app))
        assertEquals(com.shilapi.xcertplay.orchestration.WirelessHotspotMode.EXISTING_WIFI,
            AirPlayPersistence.loadWirelessHotspotMode(app))
        assertEquals("USB", preference("defaultConnectionMode").toString())
        assertEquals(false, preference("autoConnectWireless"))
        assertEquals(CarPlayHostActivity::class.java.name, shadowOf(screen).nextStartedActivity?.component?.className)
        click(R.string.connect_with_usb)
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
    }

    @Test fun hotspotEntryCanReturnToGuideWithoutChangingTransport() {
        open("setup")
        click(R.string.settings_kia_hotspot_title)
        assertTrue(buttons().any { it.text == screen.getString(R.string.open_car_hotspot_settings) })
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "navigateBack")
        assertEquals("setup", ReflectionHelpers.getField<String>(screen, "page"))
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
    }

    private fun open(page: String? = null) {
        val intent = Intent(app, DiPlayActivity::class.java).apply { if (page != null) putExtra("page", page) }
        activity = Robolectric.buildActivity(DiPlayActivity::class.java, intent).setup()
        ReflectionHelpers.setField(screen, "setupError", null)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
    }

    private fun step(step: Int) {
        ReflectionHelpers.setField(screen, "setupStep", step)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
    }

    private fun click(id: Int) {
        buttons().single { it.text.toString() == screen.getString(id) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertUsbSaved() {
        assertEquals("usb", prefs.getString("default_connection_mode", null))
        assertFalse(AirPlayPersistence.loadWirelessEnabled(app))
    }

    private fun assertUsbProjectionStarted() {
        assertUsbSaved()
        assertNull(prefs.getString("phone_address", null))
        assertEquals(CarPlayHostActivity::class.java.name, shadowOf(screen).nextStartedActivity?.component?.className)
    }

    private fun assertNoWirelessSelectors() {
        val forbidden = listOf(R.string.choose_iphone, R.string.wifi_direct,
            R.string.settings_built_in_car_hotspot_recommended, R.string.existing_wifi_title).map(screen::getString)
        assertFalse(buttons().any { button -> forbidden.any { it in button.text.toString() } })
    }

    private fun preference(name: String): Any? {
        val type = Class.forName("com.shilapi.xcertplay.DiPlayPreferences")
        return type.getDeclaredMethod(name, Context::class.java).invoke(type.getField("INSTANCE").get(null), app)
    }

    private fun buttons() = views(screen.window.decorView).filterIsInstance<Button>().toList()
    private fun labels() = views(screen.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }
}
