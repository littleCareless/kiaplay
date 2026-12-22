package com.shilapi.xcertplay

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.update.UpdateAvailability
import com.shilapi.xcertplay.update.UpdateRelease
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "en-w900dp-h600dp-land")
class UpdateHomeAvailabilityTest {
    private val application: Application = RuntimeEnvironment.getApplication()

    @After fun clear() = UpdateAvailability.clearAllForTest(application)

    @Test fun cachedUpdateAppearsBelowTheVersionAndOpensTheExistingDownloadFlow() {
        val release = release()
        UpdateAvailability.save(application, release)
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        val text = activity.getString(R.string.update_available_home)
        val update = descendants(activity.window.decorView).filterIsInstance<TextView>()
            .single { it.text == text }

        assertTrue(update.isClickable)
        assertTrue(update.isFocusable)
        assertEquals(DiPlayPalette.DARK.warning, update.currentTextColor)
        update.performClick()

        assertEquals(SettingsCategory.ABOUT, ReflectionHelpers.getField<SettingsCategory>(activity, "settingsCategory"))
        assertTrue(descendants(activity.window.decorView).filterIsInstance<TextView>().any {
            it.text == activity.getString(R.string.update_download)
        })
        controller.pause().stop().destroy()
    }

    @Config(sdk = [29], qualifiers = "en-w400dp-h900dp-port")
    @Test fun cachedUpdateKeepsAnArmLengthTargetInCompactHome() {
        val release = release()
        UpdateAvailability.save(application, release)
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        val update = descendants(activity.window.decorView).filterIsInstance<TextView>().single {
            it.text == activity.getString(R.string.update_available_home)
        }

        assertTrue(update.minHeight >= (48 * activity.resources.displayMetrics.density).toInt())
        assertTrue(update.isClickable)
        controller.pause().stop().destroy()
    }

    @Test fun anUpdateFoundWhileDiPlayWasInTheBackgroundShowsWhenHomeReturns() {
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        val text = activity.getString(R.string.update_available_home)
        fun shown() = descendants(activity.window.decorView).filterIsInstance<TextView>().any { it.text == text }
        assertFalse(shown())

        // The check after opening finds a release while CarPlay is in front.
        controller.pause().stop()
        UpdateAvailability.save(application, release())
        controller.start().resume()

        assertTrue(shown())
        controller.pause().stop().destroy()
    }

    @Test fun theOfferDialogIsOffByDefault() {
        UpdateAvailability.save(application, release())
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        controller.pause().stop().destroy()
    }

    @Test fun theOptedInOfferDialogAsksOnceAndLaterKeepsTheNotice() {
        UpdateAvailability.saveOfferDialogEnabled(application, true)
        UpdateAvailability.save(application, release())
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(UpdateAvailability.shouldPrompt(application, release()))
        // The home notice stays after Later.
        assertTrue(descendants(activity.window.decorView).filterIsInstance<TextView>().any {
            it.text == activity.getString(R.string.update_available_home)
        })
        controller.pause().stop()
        controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing)
        controller.pause().stop().destroy()
    }

    /** The Settings search builds every page, About included, to index it. That is not a visit to About. */
    @Test fun searchingSettingsDoesNotSpendTheOffer() {
        UpdateAvailability.saveOfferDialogEnabled(application, true)
        UpdateAvailability.save(application, release())
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        // An offer already up from opening is closed unanswered, so the one below is made after the
        // search; leaving Home first keeps a queued offer from opening in the meantime.
        ReflectionHelpers.setField(activity, "page", "settings")
        ShadowAlertDialog.getLatestAlertDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        ReflectionHelpers.callInstanceMethod<Any>(activity, "buildSettingsSearchIndex")
        ReflectionHelpers.setField(activity, "page", "home")
        ReflectionHelpers.callInstanceMethod<Unit>(activity, "maybeShowUpdateDialog")
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing)
        controller.pause().stop().destroy()
    }

    @Test fun aSavedReleaseIsOfferedWithoutChangingStateWhileTheRowIsBuilt() {
        UpdateAvailability.save(application, release(notes = "Fixes wireless CarPlay over the car hotspot."))
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()

        // The Settings search builds the About page detached; that must not start the update flow.
        ReflectionHelpers.setField(activity, "page", "settings")
        ReflectionHelpers.callInstanceMethod<Any>(activity, "buildSettingsSearchIndex")
        assertEquals("IDLE", ReflectionHelpers.getField<Any>(activity, "updateStage").toString())
        assertNull(ReflectionHelpers.getField<UpdateRelease>(activity, "updateRelease"))

        ReflectionHelpers.callInstanceMethod<Unit>(activity, "openSettingsCategory",
            ReflectionHelpers.ClassParameter(SettingsCategory::class.java, SettingsCategory.ABOUT))
        fun shows(text: String) = descendants(activity.window.decorView).filterIsInstance<TextView>()
            .any { it.text == text }
        assertTrue(shows(activity.getString(R.string.update_latest_version, "v99.0.0")))
        assertTrue(shows("Fixes wireless CarPlay over the car hotspot."))
        assertTrue(shows(activity.getString(R.string.update_download)))
        assertTrue(shows(activity.getString(R.string.update_check)))

        controller.pause().stop().destroy()
    }

    private fun release(notes: String = "") = UpdateRelease(
        tagName = "v99.0.0",
        apkName = "KiaPlay.apk",
        apkUrl = "https://example.com/KiaPlay.apk",
        checksumsUrl = "https://example.com/SHA256SUMS.txt",
        releaseNotes = notes,
    )

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            yieldAll(descendants(view.getChildAt(index)))
        }
    }
}
