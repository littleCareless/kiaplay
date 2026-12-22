package com.shilapi.xcertplay

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Required layout evidence for the shortened advanced display card at 1.5x font scale. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SvmSettingsScreenshotsTest {
    @Test fun videoOutputFitsCompactFullAndRtlWithLargeFonts() {
        val activity = Robolectric.buildActivity(DiPlayActivity::class.java).get()
        activity.setTheme(android.R.style.Theme_Material_NoActionBar)
        try {
            for ((name, widthDp, tag) in listOf(
                Triple("compact-zh", 320, "zh-CN"),
                Triple("full-zh", 1000, "zh-CN"),
                Triple("compact-ar", 320, "ar-SA"),
            )) {
                val locale = Locale.forLanguageTag(tag)
                val config = Configuration(activity.resources.configuration).apply {
                    fontScale = 1.5f
                    screenWidthDp = widthDp
                    setLocale(locale)
                    setLayoutDirection(locale)
                }
                @Suppress("DEPRECATION")
                activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
                val card = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutDirection = config.layoutDirection
                }
                DiPlayActivity::class.java.getDeclaredMethod("renderSections", LinearLayout::class.java, Set::class.java)
                    .apply { isAccessible = true }.invoke(activity, card, setOf(SettingsSection.DISPLAY_VIDEO_OUTPUT))
                val width = (widthDp * activity.resources.displayMetrics.density).toInt()
                // TextView auto-sizing requests another layout after the first pass.
                repeat(3) {
                    descendants(card).forEach { it.forceLayout() }
                    card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    card.layout(0, 0, width, card.measuredHeight)
                }
                for (text in descendants(card).filterIsInstance<TextView>()) {
                    val layout = text.layout ?: continue
                    if (text is android.widget.Button) assertTrue("Choice must show every wrapped line",
                        layout.height <= text.height - text.compoundPaddingTop - text.compoundPaddingBottom)
                    for (line in 0 until layout.lineCount) assertEquals(text.text.toString(), 0, layout.getEllipsisCount(line))
                }
                // An unattached, horizontally scrolling RTL TextView needs the same
                // initial bring-into-view that a real window performs before drawing.
                descendants(card).filterIsInstance<TextView>().forEach { it.bringPointIntoView(0) }
                val bitmap = Bitmap.createBitmap(width, card.measuredHeight, Bitmap.Config.ARGB_8888)
                try {
                    card.draw(Canvas(bitmap))
                    val directory = File("build/reports/svm-display-ui").apply { mkdirs() }
                    File(directory, "$name.png").outputStream().use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            activity.finish()
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
