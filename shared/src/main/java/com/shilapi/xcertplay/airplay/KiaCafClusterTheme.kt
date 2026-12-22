package com.shilapi.xcertplay.airplay

import android.content.Context
import com.shilapi.xcertplay.airplay.KiaVehicleState.Companion.Service
import com.shilapi.xcertplay.airplay.KiaVehicleState.Field
import com.shilapi.xcertplay.hud.KiaClusterTheme
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.shared.R

/** iOS CAFSingleSelectImageSetting uses parallel arrays of labels/PNG data and a zero-based UInt8. */
internal class KiaCafClusterTheme(title: String, labels: List<String>, previews: List<ByteArray>) {
    private val sectionId = "KiaCluster"
    private val section = Service(1297, 0x16000020, listOf(
        Field(1298, 0x30000019, 10, fixed = sectionId),
        Field(1299, 0x30000003, 1, fixed = 0, min = 0, max = 100, step = 1),
        Field(1300, 0x36000004, 10, fixed = "Kia"),
    ))
    private val setting = Service(1281, 0x16000016, listOf(
        Field(1282, 0x30000019, 10, fixed = "KiaClusterTheme"),
        Field(1283, 0x30000001, 10, fixed = title),
        Field(1284, 0x36000007, 13, fixed = labels),
        Field(SELECTED, 0x36000008, 1, Feature.CLUSTER_THEME, KiaClusterTheme.AREA, min = 0, max = 2, step = 1),
        Field(1286, 0x30000018, 13, fixed = previews),
        Field(1287, 0x36000006, 1, fixed = 0, min = 0, max = 15, step = 1),
        Field(1288, 0x36000028, 10, fixed = sectionId),
        Field(1289, 0x30000003, 1, fixed = 0, min = 0, max = 100, step = 1),
        Field(HIDDEN, 0x36000023, 0),
        Field(1290, 0x3000005E, 10, fixed = "car.fill"),
    ))
    val fields = (section.characteristics + setting.characteristics).associateBy { it.iid }
    val services = listOf(setting, section)

    companion object {
        fun from(context: Context) = KiaCafClusterTheme(
            context.getString(R.string.kia_cluster_theme_title),
            context.resources.getStringArray(R.array.kia_cluster_theme_labels).toList(),
            listOf("neo", "connected", "galactic").map { name ->
                context.assets.open("kia/cluster-theme/$name.png").use { it.readBytes() }
            },
        )
        const val SELECTED = 1285L
        const val HIDDEN = 1291L
    }
}
