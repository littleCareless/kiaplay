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
class AdvancedDisplaySettingsScreenshotsTest {
    @Test fun advancedDisplayFitsCompactFullAndRtlWithLargeFonts() {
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
                    .apply { isAccessible = true }.invoke(activity, card, setOf(SettingsSection.EXPERIMENTAL_DISPLAY))
                val switches = descendants(card).filterIsInstance<Switch>().toList()
                assertEquals(activity.getString(R.string.settings_carplay_same_task), switches.first().contentDescription)
                val width = (widthDp * activity.resources.displayMetrics.density).toInt()
                card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                card.layout(0, 0, width, card.measuredHeight)
                for (text in descendants(card).filterIsInstance<TextView>()) {
                    val layout = text.layout ?: continue
                    for (line in 0 until layout.lineCount) assertEquals(text.text.toString(), 0, layout.getEllipsisCount(line))
                }
                val bitmap = Bitmap.createBitmap(width, card.measuredHeight, Bitmap.Config.ARGB_8888)
                try {
                    card.draw(Canvas(bitmap))
                    val directory = File("build/reports/advanced-display-ui").apply { mkdirs() }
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
