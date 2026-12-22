package com.shilapi.xcertplay

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Button
import android.widget.TextView
import com.shilapi.xcertplay.setup.SetupGuide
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
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HumaxUsbSetupScreenshotsTest {
    @Test fun usbGuideAndHomeFitCompactFullAndRtlAtLargeFont() {
        val activity = Robolectric.buildActivity(DiPlayActivity::class.java).get()
        activity.setTheme(android.R.style.Theme_Material_NoActionBar)
        assertTrue(SetupGuide.usbFirst(activity))
        try {
            for ((layout, widthDp, tag) in listOf(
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
                for ((name, step) in listOf("connection" to 0, "iphone" to 1, "done" to 2, "home" to -1)) {
                    val content = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutDirection = config.layoutDirection
                    }
                    ReflectionHelpers.setField(activity, "setupStep", step)
                    activity.javaClass.getDeclaredMethod(if (step < 0) "home" else "setupGuide", LinearLayout::class.java)
                        .apply { isAccessible = true }.invoke(activity, content)
                    val width = (widthDp * activity.resources.displayMetrics.density).toInt()
                    content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    content.layout(0, 0, width, content.measuredHeight)
                    for (view in descendants(content).filterIsInstance<TextView>()) {
                        val text = view.layout ?: continue
                        for (line in 0 until text.lineCount) assertEquals(view.text.toString(), 0, text.getEllipsisCount(line))
                        if (view is Button) assertTrue("Clipped button: ${view.text}",
                            text.height <= view.height - view.compoundPaddingTop - view.compoundPaddingBottom)
                    }
                    val bitmap = Bitmap.createBitmap(width, content.measuredHeight, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(0xff101722.toInt())
                        content.draw(Canvas(bitmap))
                        val folder = File("build/reports/usb-setup-ui").apply { mkdirs() }
                        File(folder, "$layout-$name.png").outputStream().use {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        } finally {
            activity.finish()
        }
    }

    @Test fun receiverAndConnectionMenuUseUsbAtLargeFont() = withUsbHost { host ->
        for ((layout, widthDp, tag) in listOf(
            Triple("compact-zh", 320, "zh-CN"), Triple("full-zh", 1000, "zh-CN"),
            Triple("compact-ar", 320, "ar-SA"),
        )) {
            val locale = Locale.forLanguageTag(tag)
            val config = Configuration(host.resources.configuration).apply {
                fontScale = 1.5f; screenWidthDp = widthDp; setLocale(locale); setLayoutDirection(locale)
            }
            @Suppress("DEPRECATION")
            host.resources.updateConfiguration(config, host.resources.displayMetrics)
            val width = (widthDp * host.resources.displayMetrics.density).toInt()
            val height = (640 * host.resources.displayMetrics.density).toInt()
            for ((name, method) in listOf("receiver" to "buildContentView", "quickmenu" to "buildSettingsMenu")) {
                val view = ReflectionHelpers.callInstanceMethod<View>(host, method)
                repeat(3) {
                    descendants(view).forEach { it.forceLayout() }
                    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, width, height)
                }
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    view.draw(Canvas(bitmap))
                    val folder = File("build/reports/usb-setup-ui").apply { mkdirs() }
                    File(folder, "$layout-$name.png").outputStream().use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally { bitmap.recycle() }
            }
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
