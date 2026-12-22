package com.shilapi.xcertplay

import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
import com.shilapi.xcertplay.airplay.AirPlayConfig
import com.shilapi.xcertplay.airplay.AirPlayDisplayConfig
import com.shilapi.xcertplay.airplay.AirPlayInfoPlist
import com.shilapi.xcertplay.airplay.KiaVehicleState
import com.shilapi.xcertplay.airplay.rcs.opack.OpackCodec
import com.shilapi.xcertplay.shared.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "zh-rCN")
class KiaProjectedClusterThemeTest {
    @Test fun benchAdvertisesTheThreePackagedFactoryPreviewsThroughTheMasterSwitch() {
        val app = RuntimeEnvironment.getApplication()
        ShadowBuild.setDevice("marble")
        ShadowBuild.setManufacturer("Xiaomi")
        app.applicationInfo.flags = app.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        KiaCenterSettings.setEnabled(app, true)
        val car = requireNotNull(KiaVehicleState.forDevice(app))
        val config = AirPlayConfig("Kia", "id", "bt", "1", AirPlayDisplayConfig(1280, 720), kiaVehicle = car)
        val info = AirPlayInfoPlist.build(config)
        val panel = (info["displayPanels"] as List<*>).first() as Map<*, *>
        assertEquals("Center_Display", panel["uid"])
        assertEquals(panel["uid"], ((panel["initialVideoStreams"] as List<*>).single() as Map<*, *>)["uuid"])
        assertTrue((info["hidDevices"] as List<*>).all { (it as Map<*, *>)["displayUUID"] == panel["uid"] })
        val vsp = info["vehicleStateProtocolInfo"] as Map<*, *>
        val plugin = (vsp["pluginConfigs"] as List<*>).single() as Map<*, *>
        val accessories = plugin["accessories"] as List<*>
        val message = mapOf("command" to "configResponse", "transactionID" to Long.MAX_VALUE,
            "values" to mapOf("accessories" to accessories))
        val bytes = OpackCodec.encode(mapOf("pluginID" to 0, "pluginData" to OpackCodec.encode(message)))
        assertTrue("Configuration is ${bytes.size} bytes", bytes.size <= 65535)
        val automaker = accessories.filterIsInstance<Map<*, *>>().single { it["type"] == 0x05000001 }
        val services = (automaker["services"] as List<*>).filterIsInstance<Map<*, *>>()
        fun fields(service: Map<*, *>) =
            (service["characteristics"] as List<*>).filterIsInstance<Map<*, *>>().associateBy { it["type"] }
        val switches = services.filter { it["type"] == 0x16000001 }.map(::fields)
        assertEquals(listOf("迎宾音", "大灯延时关闭", "仪表雨刷和灯光提示"),
            switches.map { it.getValue(0x30000001)["initialValue"] })
        assertTrue(switches.all { it.getValue(0x36000006)["initialValue"] == 0 &&
            it.getValue(0x36000023)["initialValue"] == false && it.getValue(0x30000002)["writable"] == true })
        val media = fields(services.single { it["type"] == 0x16000004 })
        assertEquals(1, media.getValue(0x36000006)["initialValue"])
        assertEquals(listOf(mapOf("userVisibleLabel" to "FM", "disabled" to false),
            mapOf("userVisibleLabel" to "AM", "disabled" to false)), media.getValue(0x36000024)["initialValue"])
        assertEquals(true, media.getValue(0x30000061)["writable"])
        assertEquals(0L, media.getValue(0x30000061)["initialValue"])
        val setting = services.single { it["type"] == 0x16000016 }
        val fields = (setting["characteristics"] as List<*>).filterIsInstance<Map<*, *>>().associateBy { it["type"] }
        assertEquals("仪表主题", fields.getValue(0x30000001)["initialValue"])
        val labels = listOf("古典主题", "智能天气主题", "多维动态空间主题")
        assertEquals(labels, app.resources.getStringArray(R.array.kia_cluster_theme_labels).toList())
        assertEquals(labels, fields.getValue(0x36000007)["initialValue"])
        val images = fields.getValue(0x30000018)["initialValue"] as List<*>
        assertEquals(3, images.size)
        listOf("neo", "connected", "galactic").forEachIndexed { i, name ->
            val data = images[i] as ByteArray
            app.assets.open("kia/cluster-theme/$name.png").use { assertArrayEquals(it.readBytes(), data) }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            assertEquals(384, bounds.outWidth)
            assertEquals(324, bounds.outHeight)
        }
        assertEquals(3, images.map { (it as ByteArray).contentHashCode() }.distinct().size)
        KiaCenterSettings.setEnabled(app, false)
        assertFalse("vehicleStateProtocolInfo" in AirPlayInfoPlist.build(config))
    }
}
