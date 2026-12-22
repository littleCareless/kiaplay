package com.shilapi.xcertplay

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.nio.file.Files
import java.nio.file.Paths

/** Required visual checks for the revised navigation settings at large font sizes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsCleanupScreenshotTest {
    private var activity: DiPlayActivity? = null
    @After fun reset() {
        activity?.finish()
        AppAppearanceRuntime.resetForTest()
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test @Config(sdk = [29], qualifiers = "zh-rCN-w320dp-h600dp-xhdpi")
    fun compactChineseLargeFont() = capture("compact-zh")

    @Test @Config(sdk = [29], qualifiers = "zh-rCN-w1000dp-h700dp-xhdpi")
    fun expandedChineseLargeFont() = capture("expanded-zh")

    @Test @Config(sdk = [29], qualifiers = "ar-ldrtl-w320dp-h600dp-xhdpi")
    fun compactArabicLargeFont() = capture("compact-ar-rtl")

    private fun capture(name: String) {
        RuntimeEnvironment.setFontScale(1.3f)
        val context = RuntimeEnvironment.getApplication()
        for (prefs in listOf("diplay", "xcertplay_airplay", "kiaplay_outputs"))
            context.getSharedPreferences(prefs, 0).edit().clear().commit()
        val screen = Robolectric.buildActivity(DiPlayActivity::class.java,
            Intent(context, DiPlayActivity::class.java).putExtra("page", "settings")).setup().get()
        activity = screen
        ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.NAVIGATION)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
        val root = screen.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val metrics = screen.resources.displayMetrics
        root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        shadowOf(Looper.getMainLooper()).idle()
        fun descendants(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
        }
        val kiaTitle = descendants(root).filterIsInstance<TextView>()
            .first { it.text.toString() == screen.getString(R.string.settings_kia_cluster_guidance) }
        val guidanceCard = generateSequence(kiaTitle as View) { it.parent as? View }
            .first { it.background is android.graphics.drawable.GradientDrawable }
        for ((suffix, target) in listOf(name to root, "$name-guidance" to guidanceCard)) {
            assertTrue("Measured settings view must have content", target.width > 0 && target.height > 0)
            val bitmap = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(DiPlayPalette.of(screen.currentAppNight).background)
                target.draw(canvas)
                val output = Paths.get("build/reports/settings-cleanup-ui/$suffix.png")
                Files.createDirectories(output.parent)
                Files.newOutputStream(output).use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
        }
    }
}
