package com.shilapi.xcertplay.airplay

import android.content.Context
import com.shilapi.xcertplay.airplay.KiaVehicleState.Companion.Service
import com.shilapi.xcertplay.airplay.KiaVehicleState.Field
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.shared.R

/** CAFAutomakerSettings partitions the grey car's General controls and Radio's Media controls by category. */
internal class KiaCafPreferences(context: Context, hasRadio: Boolean) {
    private data class Toggle(val id: Int, val feature: Feature, val label: Int) {
        val valueId get() = id + 6L
        val hiddenId get() = id + 7L
    }
    private val toggles = listOf(
        Toggle(1320, Feature.WELCOME_SOUND, R.string.kia_welcome_sound),
        Toggle(1330, Feature.HEADLAMP_DELAY, R.string.kia_headlamp_delay),
        Toggle(1340, Feature.WIPER_LIGHT_DISPLAY, R.string.kia_wiper_light_display),
    )
    val services = buildList {
        add(section(1310, "KiaVehicle", context.getString(R.string.kia_vehicle_preferences), 1))
        toggles.forEachIndexed { index, item ->
            add(Service(item.id, 0x16000001, metadata(item.id, item.feature.name, context.getString(item.label),
                "KiaVehicle", GENERAL, index) + listOf(
                Field(item.valueId, 0x30000002, 0, item.feature),
                Field(item.hiddenId, 0x36000023, 0),
            )))
        }
        if (hasRadio) {
            add(section(1350, "KiaRadio", context.getString(R.string.kia_tuner_preferences), 0))
            add(Service(1360, 0x16000004, metadata(1360, "KiaRadioBand", context.getString(R.string.kia_radio_band),
                "KiaRadio", MEDIA, 0) + listOf(
                // CAFSingleSelectSetting takes CAFSelectSettingEntry dictionaries, not image-picker labels.
                Field(1366, 0x36000024, 13, fixed = listOf("FM", "AM").map { label ->
                    mapOf("userVisibleLabel" to label, "disabled" to false)
                }),
                Field(BAND, 0x30000061, 1, min = 0, max = 1, step = 1, writable = true),
            )))
        }
    }
    val fields = services.flatMap { it.characteristics }.associateBy { it.iid }

    fun read(iid: Long, raw: (Int, Int) -> Float?): Any? {
        val item = toggles.firstOrNull { it.valueId == iid || it.hiddenId == iid } ?: return null
        val selected = when (raw(requireNotNull(item.feature.feedback), 0)) {
            1f -> false
            2f -> true
            else -> null
        }
        return if (iid == item.hiddenId) selected == null else selected
    }

    private fun section(id: Int, identifier: String, name: String, order: Int) = Service(id, 0x16000020, listOf(
        Field(id + 1L, 0x30000019, 10, fixed = identifier),
        Field(id + 2L, 0x30000003, 1, fixed = order, min = 0, max = 100, step = 1),
        Field(id + 3L, 0x36000004, 10, fixed = name),
    ))

    private fun metadata(id: Int, identifier: String, label: String, section: String, category: Int, order: Int) = listOf(
        Field(id + 1L, 0x30000019, 10, fixed = identifier),
        Field(id + 2L, 0x30000001, 10, fixed = label),
        Field(id + 3L, 0x36000006, 1, fixed = category, min = 0, max = 6, step = 1),
        Field(id + 4L, 0x36000028, 10, fixed = section),
        Field(id + 5L, 0x30000003, 1, fixed = order, min = 0, max = 100, step = 1),
    )

    companion object {
        const val BAND = 1367L
        private const val GENERAL = 0
        private const val MEDIA = 1
    }
}
