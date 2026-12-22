package com.shilapi.xcertplay.hud

import android.content.Context

/** Read-only, time-bounded observation. Unknown ADAS values remain raw codes. */
object KiaReadOnlySnapshot {
    fun report(context: Context): String = buildString {
        appendLine("--- Vehicle RX / standard sensor snapshot (raw codes) ---")
        if (!KiaVhalReader.available()) { appendLine("vhal_prop_get unavailable"); return@buildString }
        val standards = listOf(Triple("GEAR",289408000,false), Triple("PERF_VEHICLE_SPEED",291504647,true),
            Triple("PERF_ODOMETER",291504644,true), Triple("PARKING_BRAKE_ON",287310850,false),
            Triple("FUEL_LEVEL_LOW",287310853,false))
        val all = KiaProtocolCatalog.properties(context)
        val wanted = listOf("CLU_NAVI_ROAD_INFO_DISP_ON", "NIGHT_MODE", "AUTO_LIGHT_MODE", "HVAC_ERROR_CODE",
            "SUNROOF_GLASS_ERROR", "SUNROOF_BLIND_ERROR", "HVAC_OPERATE_STATUS", "WINDOW_DETAIL_OPEN_STATUS",
            "USM_FCA", "USM_FCA_WARN", "USM_BCW", "USM_BCW_WARN", "USM_DAW", "USM_LDW_LKA", "USM_LFA",
            "USM_HBA", "USM_HDA", "USM_FVDW", "USM_RCCW_WARNING", "USM_RCTA", "USM_NSCC", "USM_NSCC_CAMERA",
            "USM_NSCC_CURVE", "USM_ADAS_WARNING_VOL", "WIPER_STATUS", "DRIVE_MODE_STATUS", "ENGINE_STATUS")
        val deadline = System.nanoTime() + 8_000_000_000L
        val requests = standards + wanted.mapNotNull { suffix ->
            all.firstOrNull { it.name=="VENDOR_CANRX_$suffix" && it.registered }?.let {Triple(it.name,it.id,it.type=="FLOAT")}
        }
        for ((name,id,float) in requests) {
            if (System.nanoTime() >= deadline) { appendLine("Snapshot incomplete: time budget reached"); break }
            val value = if (float) KiaVhalReader.readFloat(id) else KiaVhalReader.readInt(id)
            appendLine("$name=$value")
        }
        appendLine("null=unavailable; ADAS raw codes are not interpreted as active alarms")
    }
}
