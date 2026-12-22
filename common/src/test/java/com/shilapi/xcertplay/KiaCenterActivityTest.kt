package com.shilapi.xcertplay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ImageView
import android.widget.RadioButton
import android.app.AlertDialog
import com.shilapi.xcertplay.airplay.KiaCenterVehicle
import com.shilapi.xcertplay.airplay.KiaCenterVehicle.Climate
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.shared.R as VehicleR
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiaCenterActivityTest {
    class TestScreen : KiaCenterActivity() {
        override fun vehicle(): KiaCenterVehicle = fake
    }
    class Source : KiaCenterVehicle {
        val values = ConcurrentHashMap<Climate, Any>()
        val writes = CopyOnWriteArrayList<Pair<Climate, Any>>()
        @Volatile var theme: Int? = null
        val themeWrites = CopyOnWriteArrayList<Int>()
        override fun clusterTheme() = theme
        override fun setClusterTheme(value: Int): Boolean {
            themeWrites += value
            return true
        }
        override fun driving() = KiaCenterVehicle.Driving(0, "P", 1234, 800, 15)
        override fun read(control: Climate) = values[control]
        override fun set(control: Climate, value: Any): Boolean {
            writes += control to value
            return true // The hardware reply arrives independently.
        }
    }

    @After fun reset() { RuntimeEnvironment.setFontScale(1f) }

    @Test fun readbackAndExplicitSelectionShareOneControlWithoutAnOptimisticEcho() {
        KiaCenterSettings.setEnabled(RuntimeEnvironment.getApplication(), true)
        fake = Source()
        fake.values[Climate.LEFT_TEMPERATURE] = 21.5
        val controller = Robolectric.buildActivity(TestScreen::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val left = tile(root, activity.getString(R.string.kia_center_left_temp))
            until { value(left).contains("21.5") }
            assertTrue(fake.writes.isEmpty())
            left.performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val index = Climate.LEFT_TEMPERATURE.choices().indexOf(22.0)
            dialog.listView.performItemClick(null, index, index.toLong())
            until { fake.writes.isNotEmpty() && left.isEnabled }
            assertEquals(listOf(Climate.LEFT_TEMPERATURE to 22.0), fake.writes.toList())
            assertTrue(value(left).contains("21.5"))
            fake.values[Climate.LEFT_TEMPERATURE] = 22.0
            until { value(left).startsWith("22") }
            controller.pause()
            assertEquals("—", value(left))
            controller.resume()
            until { value(left).startsWith("22") }
            assertEquals(1, fake.writes.size)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun themePreviewsRequireConfirmationAndOnlyReadbackChangesTheCurrentTheme() {
        KiaCenterSettings.setEnabled(RuntimeEnvironment.getApplication(), true)
        fake = Source()
        val controller = Robolectric.buildActivity(TestScreen::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val tile = tile(root, activity.getString(VehicleR.string.kia_cluster_theme_title))
            val labels = activity.resources.getStringArray(VehicleR.array.kia_cluster_theme_labels)
            assertEquals(View.GONE, tile.visibility)
            fake.theme = 2
            until { tile.visibility == View.VISIBLE && value(tile) == labels[1] }
            tile.performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val views = descendants(dialog.window!!.decorView)
            val buttons = views.filterIsInstance<RadioButton>().toList()
            val preview = views.filterIsInstance<ImageView>().single { it.contentDescription == labels[1] }
            assertEquals(labels.toList(), buttons.map { it.text.toString() })
            assertTrue(buttons[1].isChecked)
            val seen = mutableSetOf(preview.drawable)
            for (index in listOf(0, 2)) {
                buttons[index].performClick()
                assertEquals(labels[index], preview.contentDescription)
                assertTrue(seen.add(preview.drawable))
            }
            assertTrue(fake.themeWrites.isEmpty())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            until { fake.themeWrites.toList() == listOf(3) && tile.isEnabled }
            assertEquals(labels[1], value(tile))
            fake.theme = 3
            until { value(tile) == labels[2] }
            tile.performClick()
            val cancel = ShadowAlertDialog.getLatestAlertDialog()
            descendants(cancel.window!!.decorView).filterIsInstance<RadioButton>().first().performClick()
            cancel.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(3), fake.themeWrites.toList())

            tile.performClick()
            val pending = ShadowAlertDialog.getLatestAlertDialog()
            // Zero is an unavailable OEM feedback code and must never become a selectable option.
            fake.theme = 0
            until { tile.visibility == View.GONE && !pending.isShowing }
            controller.pause()
            fake.theme = 1
            controller.resume()
            until { value(tile) == labels[0] && tile.visibility == View.VISIBLE }
            assertEquals(listOf(3), fake.themeWrites.toList())
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun directLaunchAndAnAlreadyOpenPanelHonorTheMasterSwitch() {
        val app = RuntimeEnvironment.getApplication()
        assertFalse(KiaCenterSettings.enabled(app))
        val blocked = Robolectric.buildActivity(TestScreen::class.java).create()
        assertTrue(blocked.get().isFinishing)
        blocked.destroy()
        val manual = Robolectric.buildActivity(KiaVehicleActivity::class.java).create()
        assertTrue(manual.get().isFinishing)
        manual.destroy()
        KiaCenterSettings.setEnabled(app, true)
        val active = Robolectric.buildActivity(TestScreen::class.java).setup()
        try {
            assertFalse(active.get().isFinishing)
            KiaCenterSettings.setEnabled(app, false)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(active.get().isFinishing)
        } finally { active.pause().stop().destroy() }
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h600dp-xhdpi")
    fun compactCenter() = screenshot("compact-zh")
    @Test @Config(qualifiers = "zh-rCN-w1024dp-h600dp-xhdpi")
    fun fullCenter() = screenshot("full-zh")
    @Test @Config(qualifiers = "ar-ldrtl-w480dp-h620dp-xhdpi")
    fun rtlCenter() = screenshot("rtl-ar")

    private fun screenshot(name: String) {
        KiaCenterSettings.setEnabled(RuntimeEnvironment.getApplication(), true)
        RuntimeEnvironment.setFontScale(1.3f)
        fake = Source().apply {
            theme = 2
            values.putAll(mapOf(Climate.LEFT_TEMPERATURE to 21.5, Climate.RIGHT_TEMPERATURE to 22.5,
                Climate.FAN to 3L, Climate.AC to true, Climate.RECIRCULATION to false,
                Climate.AUTO to true, Climate.SYNC to false))
        }
        val controller = Robolectric.buildActivity(TestScreen::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            until { value(tile(root, activity.getString(R.string.kia_sync))) != "—" }
            val d = activity.resources.displayMetrics
            root.measure(View.MeasureSpec.makeMeasureSpec(d.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(d.heightPixels, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, d.widthPixels, d.heightPixels)
            save(root, name)
            tile(root, activity.getString(VehicleR.string.kia_cluster_theme_title)).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = ShadowAlertDialog.getLatestAlertDialog().window!!.decorView
            // Standalone Robolectric dialog drawing has no window inset provider.
            if (!dialog.isAttachedToWindow) descendants(dialog).forEach { it.scrollIndicators = 0 }
            dialog.measure(View.MeasureSpec.makeMeasureSpec(d.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(d.heightPixels, View.MeasureSpec.AT_MOST))
            dialog.layout(0, 0, dialog.measuredWidth, dialog.measuredHeight)
            save(dialog, "theme-$name")
            assertTrue(fake.themeWrites.isEmpty())
            assertTrue(fake.writes.isEmpty())
        } finally { controller.pause().stop().destroy() }
    }

    private fun save(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            view.draw(Canvas(bitmap))
            val file = File("build/reports/kia-center/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
    }

    private fun tile(root: View, title: String): ViewGroup =
        descendants(root).filterIsInstance<TextView>().first { it.text == title }.parent as ViewGroup
    private fun value(tile: ViewGroup) = (tile.getChildAt(1) as TextView).text.toString()
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
    private fun until(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 8_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for centre display" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }
    companion object { private var fake = Source() }
}
