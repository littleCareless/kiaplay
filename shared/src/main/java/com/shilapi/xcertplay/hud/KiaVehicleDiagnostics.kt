package com.shilapi.xcertplay.hud

import android.content.Context
import android.media.AudioManager
import java.io.File

object KiaVehicleDiagnostics {
    private val states = listOf(
        "01 VHAL: typed dictionary; reads bounded; body writes whitelist only",
        "02 CLU: iAP2 TBT/distance/road/ETA; auxiliary outputs respect Kia switch",
        "03 TP: 1179/F4/UTF16BE; payload <=256 bytes; waypoint index0..7",
        "04 STD ADAS: frame202/203/204/205/206/207/458 writer; no inferred road payloads",
        "05 ETA: remaining distance and arrival from iAP2; invalid fields retain sentinel",
        "06 Tunnel: output API only; iAP2 has no tunnel feed; body automation not activated",
        "07 Settings/CAN: full binding catalog; factory SettingSync/UserProfile retains ownership",
        "08 SWC: Humax explicit GLOBAL_BUTTON; session-gated receivers; native volume/source retained",
        "09 Appearance: vehicle preference + night/auto-light -> CarPlay SYSTEM; manual mode respected",
        "10 Tools: get/set bounded; monitor/print/cfg/event inventory only; no event injection",
        "11 GPS/ADAS: existing GPS compass + NSCC probes; no uncalibrated NSCC-to-warning inference",
        "12 iAP2: navigation + Siri HID; call state subscription retained",
        "13 CarLife: reference catalog only; this APK is a CarPlay host",
        "14 MCAN: Apple-to-MCAN mapping with regression tests; full reference tables retained",
        "15 Media title: factory type!=12 guard; no verified media TP encoder/receiver, no writes",
        "16 NavigationCluster: direct VHAL avoids missing private DestinationName methods",
        "17 Bytecode tools: evidence/provenance only; not a runtime protocol",
        "18 Audio: media1/nav12/Siri16/call2/ring6; actual bus assignment requires dumpsys on car",
        "19 MCU audio: BE header + validated codec/event parser; not enabled as a second ducking owner",
        "20 Audio design: usage-based Humax default + prompt focus; saved overrides retained; no invented LAS",
        "21 Phone: CALL answer/hangup/Siri dial + END; car Bluetooth mode retains native HFP keys",
        "22 Android Auto: firmware has no host/stack; not implemented by CarPlay integration",
        "23 Destination: TP codec/API, no invented private class or unsupported iAP2 field mapping",
        "24 Body: four window areas, sunroof/shade; stationary read required; unknown/unregistered controls omitted",
        "25 HVAC: typed Celsius/zone/fan/mode/sync/heat/ventilation controls; user-triggered only",
        "26 Diagnostic: read-only privileged OBD + registered subsystem errors; no clear/remote/factory writes",
        "27 ADAS: all16 known RX status IDs in snapshot; unknown warning levels remain raw, no TX changes",
        "28 Sensors: speed/gear/parking brake strengthen manual body gate; odometer/low-fuel read only",
        "29 System/TMS/BLE/EVS: capability inventory only; no undocumented byte commands, VIN collection, SOS/reset/upgrade writes",
        "30 Car services: optional driving-state/app-focus observers; projection/system privilege requirements reported",
        "31 Maintenance: local95percent algorithm, explicit service baseline only; original maintenance page entry; no CLU_SERVICE writes",
    )
    fun report(context: Context): String = buildString {
        appendLine("--- Kia/Humax integration ---")
        appendLine("Profile detected=${KiaVehiclePlatform.detected()} controls=${OutputSettings.humaxControls(context)} kiaCluster=${OutputSettings.kiaCluster(context)}")
        appendLine(KiaProtocolCatalog.report(context))
        val all = KiaProtocolCatalog.properties(context)
        appendLine("Dictionary registration evidence: ${all.count { it.registered }}/${all.size}; runtime authorization not implied")
        appendLine("Tools: " + listOf("get", "set", "monitor", "print", "cfg_get", "event").joinToString { "$it=${File("/vendor/bin/vhal_prop_$it").isFile}" })
        val audio = context.getSystemService(AudioManager::class.java)
        appendLine("Audio outputs: " + audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.joinToString { "${it.type}:${it.productName}" })
        appendLine("Call phase=${CarPlayCalls.current()?.phase ?: "IDLE"}; caller identifiers excluded")
        states.forEach { appendLine(it) }
        appendLine(KiaReadOnlySnapshot.report(context))
        appendLine(KiaObdDiagnostics.report(context))
        appendLine(KiaMaintenance.report(context))
        appendLine("Readback/tool acceptance does not prove CAN delivery or visible cluster/body behavior.")
    }
}
