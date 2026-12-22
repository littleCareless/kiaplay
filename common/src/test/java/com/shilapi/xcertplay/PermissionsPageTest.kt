package com.shilapi.xcertplay

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import com.shilapi.xcertplay.AdaptiveSettingsUiTest.AdbAccessProbe
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.AdbAccess
import com.shilapi.xcertplay.network.CarHotspotSettings
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers

/**
 * The Permissions page (upstream PR #1453, adapted): every grant in one card, a warning only
 * about grants a switched-on feature needs, and "Check ADB access" answered in place through
 * KiaPlay's AdbAccess. The BYD vehicle-data cases upstream are not ported.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "en-w600dp-h700dp", shadows = [AdbAccessProbe::class])
class PermissionsPageTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val screens = mutableListOf<DiPlayActivity>()

    @After fun tearDown() {
        screens.forEach { it.finish() }
        AdbAccessProbe.finish()
        CarHotspotSettings.setEnabled(context, false)
        for (name in listOf("diplay", "xcertplay_airplay")) {
            context.getSharedPreferences(name, 0).edit().clear().commit()
        }
    }

    private fun openSettings(): DiPlayActivity = Robolectric.buildActivity(
        DiPlayActivity::class.java,
        android.content.Intent(context, DiPlayActivity::class.java).putExtra("page", "settings"),
    ).setup().get().also { screens += it }

    private fun openCategory(screen: DiPlayActivity, category: SettingsCategory) {
        ReflectionHelpers.setField(screen, "settingsCategory", category)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
    }

    private fun openPermissions(): DiPlayActivity {
        AdbAccessProbe.workers.clear()
        AdbAccessProbe.entered = CountDownLatch(1)
        val screen = openSettings()
        descendants(screen.window.decorView)
            .single { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_permissions)) }
            .performClick()
        assertTrue(AdbAccessProbe.entered.await(10, TimeUnit.SECONDS))
        AdbAccessProbe.joinPermissionsChecks()
        shadowOf(Looper.getMainLooper()).idle()
        return screen
    }

    // Every grant has one home; the feature switches stay with their features.
    @Test fun permissionsPageCentralizesEveryGrantInOneCard() {
        val screen = openPermissions()
        val labels = texts(screen).map { it.text.toString() }
        assertTrue(labels.any { it == screen.getString(R.string.settings_write_settings_granted) ||
            it == screen.getString(R.string.settings_write_settings_missing) })
        assertTrue(labels.any { it == screen.getString(R.string.center_map_overlay_allowed) ||
            it == screen.getString(R.string.settings_permission_overlay_missing) })
        assertTrue(labels.any { it == screen.getString(R.string.usb_auto_confirm_status_on) ||
            it == screen.getString(R.string.settings_permission_accessibility_missing) })
        assertTrue(labels.contains(screen.getString(R.string.app_permissions)))
        assertTrue(labels.contains(screen.getString(R.string.settings_permission_grant_adb)))
        assertTrue(labels.contains(screen.getString(R.string.adb_access_ready)))
        assertFalse(labels.contains(screen.getString(R.string.btn_auto_apply_permissions)))
        // The USB auto-confirm switch itself stays in Connection.
        assertFalse(labels.contains(screen.getString(R.string.usb_auto_confirm_title)))
    }

    // A head unit without local ADB has nothing to approve: name the cause, offer no approval button.
    @Test fun permissionsPageNamesMissingLocalAdbWithoutAnApprovalButton() {
        AdbAccessProbe.result = AdbAccess.State.ADB_OFF
        val screen = openPermissions()
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.adb_off) })
        assertTrue(texts(screen).none { it.text == screen.getString(R.string.adb_not_approved) })
        assertTrue(texts(screen).none {
            it.text == screen.getString(R.string.check_adb_access) && it.visibility == View.VISIBLE
        })
    }

    // "Check ADB access" is the one tap here that may raise the car's approval dialog. It grants
    // nothing by itself, and the page shows the new state in place once the car has answered.
    @Test fun permissionsPageApprovesLocalAdbFromItsOwnButton() {
        AdbAccessProbe.result = AdbAccess.State.NOT_APPROVED
        AdbAccessProbe.granted = AdbAccess.State.READY
        val screen = openPermissions()
        val approve = texts(screen).single { it.text == screen.getString(R.string.check_adb_access) }
        assertEquals(View.VISIBLE, approve.visibility)
        val shown = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")

        approve.performClick()
        AdbAccessProbe.joinPermissionsChecks()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(AdbAccessProbe.asked)
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.adb_access_ready) })
        // A check right after the approval can still be refused, so the page shows the answer itself.
        assertSame(shown, ReflectionHelpers.getField<ScrollView>(screen, "rootScroll"))
        assertEquals(screen.getString(R.string.adb_access_ready), ShadowToast.getTextOfLatestToast())
        assertFalse(ReflectionHelpers.getField<Boolean>(screen, "adbSwitchChangePending"))
        assertTrue(texts(screen).none {
            it.text == screen.getString(R.string.check_adb_access) && it.visibility == View.VISIBLE
        })
    }

    // The car's dialog can stay open for a minute. A page opened meanwhile is not drawn again.
    @Test fun adbApprovalThatEndsOnAnotherPageLeavesThatPageAlone() {
        AdbAccessProbe.result = AdbAccess.State.NOT_APPROVED
        AdbAccessProbe.granted = AdbAccess.State.READY
        AdbAccessProbe.answer = CountDownLatch(1)
        val screen = openPermissions()
        texts(screen).single { it.text == screen.getString(R.string.check_adb_access) }.performClick()
        openCategory(screen, SettingsCategory.DISPLAY)
        val shown = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")

        AdbAccessProbe.answer.countDown()
        AdbAccessProbe.joinPermissionsChecks()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(screen.getString(R.string.adb_access_ready), ShadowToast.getTextOfLatestToast())
        assertSame(shown, ReflectionHelpers.getField<ScrollView>(screen, "rootScroll"))
        assertEquals(SettingsCategory.DISPLAY,
            ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
    }

    // A grant nobody uses is plain status. It turns into a warning once a switched-on feature needs it.
    @Test
    @Config(shadows = [AdbAccessProbe::class, HomeHotspotAccessTest.WritePermission::class])
    fun permissionsPageWarnsOnlyAboutGrantsASwitchedOnFeatureNeeds() {
        HomeHotspotAccessTest.WritePermission.allowed = false
        ShadowSettings.setCanDrawOverlays(false)
        fun usageAccess(mode: Int) = shadowOf(context.getSystemService(android.app.AppOpsManager::class.java))
            .setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName, mode)
        usageAccess(android.app.AppOpsManager.MODE_IGNORED)
        val screen = openSettings()
        fun colours(): Map<String, Int> {
            AdbAccessProbe.entered = CountDownLatch(1)
            openCategory(screen, SettingsCategory.PERMISSIONS)
            assertTrue(AdbAccessProbe.entered.await(10, TimeUnit.SECONDS))
            AdbAccessProbe.joinPermissionsChecks()
            shadowOf(Looper.getMainLooper()).idle()
            return texts(screen).associate { it.text.toString() to it.currentTextColor }
        }
        val write = screen.getString(R.string.settings_write_settings_missing)
        val overlay = screen.getString(R.string.settings_permission_overlay_missing)
        val accessibility = screen.getString(R.string.settings_permission_accessibility_missing)
        val usage = screen.getString(R.string.center_map_auto_hide_needed)
        try {
            val unused = colours()
            listOf(write, overlay, accessibility).forEach {
                assertEquals(it, DiPlayPalette.DARK.secondaryText, unused.getValue(it))
            }
            // The fix stays one tap away for a driver who wants the grant.
            assertTrue(screen.getString(R.string.settings_write_settings_allow) in unused)
            assertTrue(screen.getString(R.string.settings_permission_overlay_open) in unused)
            assertFalse(usage in unused)

            // Every feature that draws over other apps, or opens KiaPlay from the background, counts on its own.
            listOf<(Boolean) -> Unit>(
                { AirPlayPersistence.saveLauncherBubble(context, it) },
                { AirPlayPersistence.saveAutoStartOnBoot(context, it) },
                { AirPlayPersistence.saveCenterMapOverlay(context, it) },
            ).forEach { save ->
                save(true)
                assertEquals(DiPlayPalette.DARK.warning, colours().getValue(overlay))
                save(false)
                assertEquals(DiPlayPalette.DARK.secondaryText, colours().getValue(overlay))
            }

            CarHotspotSettings.setEnabled(context, true)
            AirPlayPersistence.saveWirelessHotspotMode(context, WirelessHotspotMode.WIFI_P2P)
            assertEquals("The hotspot is not started in this mode",
                DiPlayPalette.DARK.secondaryText, colours().getValue(write))
            AirPlayPersistence.saveWirelessHotspotMode(context, WirelessHotspotMode.MANUAL)
            AirPlayPersistence.saveCenterMapOverlay(context, true)
            val needed = colours()
            assertEquals(DiPlayPalette.DARK.warning, needed.getValue(write))
            // The map card sends the driver here for Usage Access, so its state is on the page.
            assertEquals(DiPlayPalette.DARK.warning, needed.getValue(usage))
            usageAccess(android.app.AppOpsManager.MODE_ALLOWED)
            assertEquals(DiPlayPalette.DARK.secondaryText,
                colours().getValue(screen.getString(R.string.center_map_auto_hide_active)))
            // The accessibility service is the USB auto-confirm switch itself, so off is never a fault.
            assertEquals(DiPlayPalette.DARK.secondaryText, needed.getValue(accessibility))
        } finally {
            CarHotspotSettings.setEnabled(context, false)
        }
    }

    // Before Android 10 an app may open itself from the background, so opening after the car starts needs no grant.
    @Test
    @Config(sdk = [28], shadows = [AdbAccessProbe::class])
    fun openingAfterTheCarStartsNeedsNoOverlayGrantOnOlderAndroid() {
        ShadowSettings.setCanDrawOverlays(false)
        AirPlayPersistence.saveAutoStartOnBoot(context, true)
        val screen = openSettings()
        openPermissionsCategory(screen)
        val overlay = screen.getString(R.string.settings_permission_overlay_missing)
        assertEquals(DiPlayPalette.DARK.secondaryText, texts(screen).single { it.text == overlay }.currentTextColor)
    }

    // The floating map warns about Usage Access only while it is told to hide outside the home screen.
    @Test fun usageAccessIsNoWarningForAMapThatStaysOnEveryScreen() {
        shadowOf(context.getSystemService(android.app.AppOpsManager::class.java)).setMode(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName,
            android.app.AppOpsManager.MODE_IGNORED)
        AirPlayPersistence.saveCenterMapOverlay(context, true)
        val screen = openSettings()
        for (hides in listOf(true, false)) {
            AirPlayPersistence.saveCenterMapAutoHide(context, hides)
            openPermissionsCategory(screen)
            val usage = screen.getString(R.string.center_map_auto_hide_needed)
            assertEquals(if (hides) DiPlayPalette.DARK.warning else DiPlayPalette.DARK.secondaryText,
                texts(screen).single { it.text == usage }.currentTextColor)
        }
    }

    /** Renders the Permissions page and waits for its ADB worker, so the settled page is what is read. */
    private fun openPermissionsCategory(screen: DiPlayActivity) {
        AdbAccessProbe.entered = CountDownLatch(1)
        openCategory(screen, SettingsCategory.PERMISSIONS)
        assertTrue(AdbAccessProbe.entered.await(10, TimeUnit.SECONDS))
        AdbAccessProbe.joinPermissionsChecks()
        shadowOf(Looper.getMainLooper()).idle()
    }

    // The cards that ran the ADB grant themselves now lead to the one page that does.
    @Test fun connectionLinksToThePermissionsPage() {
        val screen = openSettings()
        descendants(screen.window.decorView)
            .single { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.connection)) }
            .performClick()
        AdbAccessProbe.entered = CountDownLatch(1)
        texts(screen).first { it.text == screen.getString(R.string.settings_permission_open) }.performClick()

        assertTrue(AdbAccessProbe.entered.await(10, TimeUnit.SECONDS))
        AdbAccessProbe.joinPermissionsChecks()
        assertEquals(SettingsCategory.PERMISSIONS,
            ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.settings_permission_grant_adb) })
    }

    private fun texts(screen: DiPlayActivity) = descendants(screen.window.decorView).filterIsInstance<TextView>()

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
