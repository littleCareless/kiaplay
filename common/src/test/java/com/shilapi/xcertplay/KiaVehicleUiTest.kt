package com.shilapi.xcertplay

import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Switch
import android.widget.Spinner
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import org.junit.Assert.*
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiaVehicleUiTest {
    @After fun cleanup() { RuntimeEnvironment.setFontScale(1f); AppAppearanceRuntime.resetForTest() }
    @Test @Config(sdk=[29],qualifiers="zh-rCN-w320dp-h600dp-xhdpi")
    fun compactLargeChinese() = capture("compact-zh")
    @Test @Config(sdk=[29],qualifiers="zh-rCN-w1000dp-h700dp-xhdpi")
    fun expandedLargeChinese() = capture("expanded-zh")
    @Test @Config(sdk=[29],qualifiers="ar-ldrtl-w320dp-h600dp-xhdpi")
    fun compactLargeArabic() = capture("compact-ar-rtl")

    private fun capture(name:String) {
        RuntimeEnvironment.setFontScale(1.3f)
        val app=RuntimeEnvironment.getApplication()
        val settings=Robolectric.buildActivity(DiPlayActivity::class.java,Intent(app,DiPlayActivity::class.java).putExtra("page","settings")).setup()
        try {
            val screen=settings.get()
            for((category,title,suffix) in listOf(Triple(SettingsCategory.VEHICLE,R.string.settings_humax_controls,"wheel"),
                Triple(SettingsCategory.ADVANCED,R.string.settings_kia_center,"entry"),
                Triple(SettingsCategory.VEHICLE,R.string.settings_kia_maintenance,"maintenance"))) {
                ReflectionHelpers.setField(screen,"settingsCategory",category)
                ReflectionHelpers.callInstanceMethod<Unit>(screen,"render")
                val root=screen.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                layout(root)
                val label=all(root).filterIsInstance<TextView>().first {it.text.toString()==screen.getString(title)}
                val card=generateSequence(label as View) {it.parent as? View}.first {it.background is GradientDrawable}
                if (title == R.string.settings_kia_center) {
                    val master = all(card).filterIsInstance<Switch>().single()
                    assertTrue(master.contentDescription.toString().contains("CarPlay Ultra"))
                    assertFalse(master.isChecked)
                }
                save(card,"$name-$suffix")
                if (title == R.string.settings_kia_center) {
                    val flags = app.applicationInfo.flags
                    org.robolectric.shadows.ShadowBuild.setDevice("marble")
                    org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi")
                    app.applicationInfo.flags = flags or android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE
                    KiaCenterSettings.setEnabled(app, true)
                    ReflectionHelpers.callInstanceMethod<Unit>(screen,"render")
                    val benchRoot=screen.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                    layout(benchRoot)
                    val benchTitle=all(benchRoot).filterIsInstance<TextView>().first { it.text.toString()==screen.getString(title) }
                    val benchCard=generateSequence(benchTitle as View) {it.parent as? View}.first {it.background is GradientDrawable}
                    assertTrue(all(benchCard).any {it.contentDescription?.contains(screen.getString(R.string.kia_bench_mode)) == true ||
                        (it is TextView && it.text.contains(screen.getString(R.string.kia_bench_mode)))})
                    save(benchCard,"$name-bench")
                    app.applicationInfo.flags = flags
                    org.robolectric.shadows.ShadowBuild.setDevice("robolectric")
                    KiaCenterSettings.setEnabled(app, false)
                }
            }
        } finally {settings.pause().stop().destroy()}
        KiaCenterSettings.setEnabled(app, true)
        val body=Robolectric.buildActivity(KiaVehicleActivity::class.java).setup()
        try {
            val screen=body.get()
            val root=screen.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            layout(root)
            val sends=all(root).filterIsInstance<Button>().filter {it.text.toString()==screen.getString(R.string.kia_send)}.toList()
            assertEquals(15,sends.size)
            assertTrue("Unsupported phone must never offer real car writes",sends.all {!it.isEnabled})
            assertTrue(all(root).filterIsInstance<Spinner>().count()>15)
            save(root,"$name-controls")
            save((root as ViewGroup).getChildAt(0),"$name-controls-full")
        } finally {body.pause().stop().destroy()}
    }
    @Test @Config(sdk=[29]) fun receiversAreDiscoverableAndRestrictedToSystemInput() {
        val app=RuntimeEnvironment.getApplication()
        for(type in listOf(HumaxVoiceKeyReceiver::class.java,HumaxMediaKeyReceiver::class.java,HumaxCallKeyReceiver::class.java)) {
            val info=app.packageManager.getReceiverInfo(ComponentName(app,type),PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals("android.permission.INJECT_EVENTS",info.permission)
            assertTrue(info.enabled)
            assertTrue(info.metaData.containsKey("com.humaxdigital.metadata.GLOBAL_KEYS"))
        }
    }
    private fun all(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(all(v.getChildAt(i)))}
    private fun layout(root:View) {
        val d=root.resources.displayMetrics
        root.measure(View.MeasureSpec.makeMeasureSpec(d.widthPixels,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(d.heightPixels,View.MeasureSpec.EXACTLY))
        root.layout(0,0,d.widthPixels,d.heightPixels)
    }
    private fun save(view:View,name:String) {
        assertTrue(view.width>0 && view.height>0)
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(bitmap);canvas.drawColor(android.graphics.Color.DKGRAY);view.draw(canvas)
            val file=File("build/reports/kia-vehicle-ui/$name.png");file.parentFile!!.mkdirs()
            file.outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {bitmap.recycle()}
    }
}
