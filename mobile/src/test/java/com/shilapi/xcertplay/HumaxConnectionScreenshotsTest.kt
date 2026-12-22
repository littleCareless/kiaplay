package com.shilapi.xcertplay

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.shilapi.xcertplay.orchestration.MfiTarget
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Mobile-overlay layout evidence: USB first, secondary network paths, 1.5x fonts and RTL. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HumaxConnectionScreenshotsTest {
    @Test fun connectionPagesFitCompactFullAndRtlWithLargeFonts() {
        val app: Context = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("diplay", 0).edit().clear().commit()
        app.getSharedPreferences("xcertplay_airplay", 0).edit().clear().commit()
        AirPlayPersistence.saveMfiTarget(app, MfiTarget.USB_CH341)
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
                for ((page, method, mode) in listOf(
                    Triple("guide", "setupConnectionStep", WirelessHotspotMode.EXISTING_WIFI),
                    Triple("home", "home", WirelessHotspotMode.EXISTING_WIFI),
                    Triple("network", "kiaWirelessSetup", WirelessHotspotMode.EXISTING_WIFI),
                    Triple("hotspot", "kiaWirelessSetup", WirelessHotspotMode.MANUAL),
                )) {
                    ReflectionHelpers.setField(activity, "kiaWirelessMode", mode)
                    val content = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutDirection = config.layoutDirection
                    }
                    DiPlayActivity::class.java.getDeclaredMethod(method, LinearLayout::class.java)
                        .apply { isAccessible = true }.invoke(activity, content)
                    val width = (widthDp * activity.resources.displayMetrics.density).toInt()
                    repeat(3) {
                        descendants(content).forEach { it.forceLayout() }
                        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                        content.layout(0, 0, width, content.measuredHeight)
                    }
                    for (text in descendants(content).filterIsInstance<TextView>()) {
                        val layout = text.layout ?: continue
                        if (text is android.widget.Button) assertTrue("$name/$page: ${text.text}",
                            layout.height <= text.height - text.compoundPaddingTop - text.compoundPaddingBottom)
                        for (line in 0 until layout.lineCount) assertEquals("$name/$page: ${text.text}", 0, layout.getEllipsisCount(line))
                        text.bringPointIntoView(0)
                    }
                    val bitmap = Bitmap.createBitmap(width, content.measuredHeight, Bitmap.Config.ARGB_8888)
                    try {
                        content.draw(Canvas(bitmap))
                        val dir = File("build/reports/humax-connection-ui").apply { mkdirs() }
                        File(dir, "$name-$page.png").outputStream().use {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                    } finally { bitmap.recycle() }
                }
            }
        } finally {
            activity.finish()
            app.getSharedPreferences("diplay", 0).edit().clear().commit()
            app.getSharedPreferences("xcertplay_airplay", 0).edit().clear().commit()
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
