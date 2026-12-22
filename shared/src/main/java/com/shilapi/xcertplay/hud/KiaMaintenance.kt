package com.shilapi.xcertplay.hud

import android.content.Context

/** f19 algorithm, separate local storage. Never assumes installation date means last service. */
object KiaMaintenance {
    enum class Category(val km: Int, val days: Int) { OIL(5000,180), AIR_FILTER(15000,365), CABIN_FILTER(15000,365) }
    data class Baseline(val odometerKm: Double, val epochMillis: Long, val targetKm: Int, val targetDays: Int) {
        init {
            require(validOdometer(odometerKm) && epochMillis >= 0)
            require(targetKm in 1..100_000 && targetDays in 1..1_000)
        }
    }
    data class Progress(val distancePercent: Double?, val days: Long, val timePercent: Double, val due: Boolean)
    private fun validOdometer(value: Double): Boolean = value.isFinite() && value >= 0 && value != 1677721.5 && value != 16777215.0
    fun evaluate(baseline: Baseline, odometerKm: Double?, now: Long, suppressed: Boolean = false): Progress {
        val distance = odometerKm?.takeIf {validOdometer(it) && it >= baseline.odometerKm}
            ?.let {(it-baseline.odometerKm)/baseline.targetKm*100}
        val days = ((now.coerceAtLeast(0)-baseline.epochMillis).coerceAtLeast(0)/86_400_000)
        val percent = days.toDouble()/baseline.targetDays*100
        return Progress(distance,days,percent,!suppressed && ((distance ?: 0.0)>=95 || percent>=95))
    }
    fun setBaseline(context: Context, category: Category, baseline: Baseline) {
        context.getSharedPreferences("kia_maintenance",Context.MODE_PRIVATE).edit()
            .putString("${category.name}_km",baseline.odometerKm.toString())
            .putLong("${category.name}_date",baseline.epochMillis)
            .putInt("${category.name}_targetKm",baseline.targetKm).putInt("${category.name}_targetDays",baseline.targetDays).apply()
    }
    fun report(context: Context): String {
        val prefs=context.getSharedPreferences("kia_maintenance",Context.MODE_PRIVATE)
        if (Category.entries.none {prefs.contains("${it.name}_km")})
            return "Maintenance: no local service baseline; use the original maintenance app. No CAN/service reset writes."
        val odometer=KiaVhalReader.readFloat(291504644)?.toDouble()
        return Category.entries.joinToString("\n") { category ->
            val baseline=runCatching {
                val km=prefs.getString("${category.name}_km",null)?.toDoubleOrNull() ?: error("missing baseline")
                Baseline(km,prefs.getLong("${category.name}_date",-1),prefs.getInt("${category.name}_targetKm",category.km),prefs.getInt("${category.name}_targetDays",category.days))
            }.getOrNull()
            if(baseline==null) "Maintenance ${category.name}: not configured" else {
                val progress=evaluate(baseline,odometer,System.currentTimeMillis(),prefs.getBoolean("${category.name}_suppressed",false))
                "Maintenance ${category.name}: distancePercent=${progress.distancePercent} timePercent=${progress.timePercent} due=${progress.due}"
            }
        }
    }
}
