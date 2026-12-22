package com.shilapi.xcertplay.airplay

import android.content.Context
import com.shilapi.xcertplay.hud.KiaDrivingState
import java.io.Closeable
import kotlin.math.abs

/** Both the centre display and the iPhone use the same CAF fields and vehicle write allowlist. */
interface KiaCenterVehicle {
    enum class Climate(val iid: Long) {
        LEFT_TEMPERATURE(520), RIGHT_TEMPERATURE(534), FAN(525), AC(515),
        RECIRCULATION(528), AUTO(530), SYNC(538),
        LEFT_HEAT(1026), RIGHT_HEAT(1030), LEFT_VENTILATION(1034), RIGHT_VENTILATION(1038);

        fun choices(): List<Any> = when (this) {
            LEFT_TEMPERATURE, RIGHT_TEMPERATURE -> listOf("LO") + (34..54).map { it / 2.0 } + "HI"
            LEFT_HEAT, RIGHT_HEAT, LEFT_VENTILATION, RIGHT_VENTILATION -> (0L..3L).toList()
            FAN -> (1L..8L).toList()
            else -> listOf(true, false)
        }
    }

    data class Driving(val speedKph: Int?, val gear: String?, val odometerKm: Long?, val rpm: Int? = null, val outsideC: Int? = null)

    fun observe(): Closeable? = null
    fun clusterTheme(): Int? = null
    fun setClusterTheme(value: Int): Boolean = false
    fun driving(): Driving
    fun read(control: Climate): Any?
    fun set(control: Climate, value: Any): Boolean

    companion object {
        fun forDevice(context: Context): KiaCenterVehicle? = KiaVehicleState.forDevice(context)?.let {
            HumaxCenterVehicle(it, it::readProperty)
        }
    }
}

internal class HumaxCenterVehicle(
    private val state: KiaVehicleState,
    private val property: (Int, Int) -> Float?,
) : KiaCenterVehicle {
    override fun observe() = if (state.enabled) state.observeSetpoints() else null

    override fun clusterTheme() = state.clusterTheme()
    override fun setClusterTheme(value: Int) = state.setClusterTheme(value)

    override fun driving(): KiaCenterVehicle.Driving {
        val odometer = state.read(1798) as? Long
        val gear = when (property(KiaDrivingState.GEAR, 0)) {
            1f -> "N"
            2f -> "R"
            4f -> "P"
            8f -> "D"
            else -> null
        }
        val speed = property(KiaDrivingState.SPEED, 0)?.takeIf { it.isFinite() && abs(it) <= 100f }
        val rpm = property(0x11600305, 0)?.takeIf { it.isFinite() && it >= 0 && it < Int.MAX_VALUE }?.let(Math::round)
        // DL3C ClimateAirCleaningService -> offline ClimateWidgetProvider.
        val outside = property(0x21402003, 0)?.takeIf { it in 0f..100f && it % 1 == 0f }?.toInt()?.minus(40)
        return KiaCenterVehicle.Driving(speed?.let { Math.round(abs(it) * 3.6f) }, gear, odometer, rpm, outside)
    }

    private fun temperatureArea(control: KiaCenterVehicle.Climate): Int? = when (control) {
        KiaCenterVehicle.Climate.LEFT_TEMPERATURE -> 1
        KiaCenterVehicle.Climate.RIGHT_TEMPERATURE -> 4
        else -> null
    }

    override fun read(control: KiaCenterVehicle.Climate): Any? {
        val area = temperatureArea(control) ?: return state.read(control.iid)
        return state.readSetpoint(area)
    }

    override fun set(control: KiaCenterVehicle.Climate, value: Any): Boolean {
        val area = temperatureArea(control) ?: return state.write(control.iid, value)
        return state.writeSetpoint(area, value)
    }
}
