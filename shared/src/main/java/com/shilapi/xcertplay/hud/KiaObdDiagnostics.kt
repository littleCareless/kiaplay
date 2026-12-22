package com.shilapi.xcertplay.hud

import android.content.Context
import android.content.pm.PackageManager

object KiaObdDiagnostics {
    fun report(context: Context): String {
        if (!KiaVehiclePlatform.detected()) return "OBD2: compatible automotive platform unavailable"
        if (context.checkSelfPermission("android.car.permission.CAR_DIAGNOSTICS") != PackageManager.PERMISSION_GRANTED)
            return "OBD2: CAR_DIAGNOSTICS not granted; system/privileged deployment required. No DTC clear requested."
        var car: Any? = null
        return try {
            val type = Class.forName("android.car.Car")
            car = type.getMethod("createCar", Context::class.java).invoke(null, context)
            val manager = type.getMethod("getCarManager", String::class.java).invoke(car, "diagnostic")
                ?: return "OBD2: diagnostic service unavailable"
            val live = manager.javaClass.getMethod("getLiveFrame").invoke(manager)
            val timestamps = manager.javaClass.getMethod("getFreezeFrameTimestamps").invoke(manager) as? LongArray
            fun dtc(event: Any?): String = event?.let {
                runCatching { it.javaClass.getField("dtc").get(it)?.toString() }.getOrNull()
            }?.takeIf { it.matches(Regex("[PCBU][0-9A-Fa-f]{4}")) } ?: "none/unavailable"
            "OBD2: live=${live != null} DTC=${dtc(live)} freezes=${timestamps?.size ?: 0}; read only"
        } catch (failure: Exception) {
            "OBD2: unavailable (${failure.cause?.javaClass?.simpleName ?: failure.javaClass.simpleName})"
        } finally { car?.let { runCatching { it.javaClass.getMethod("disconnect").invoke(it) } } }
    }
}
