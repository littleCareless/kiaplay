package com.shilapi.xcertplay.hud

import android.content.Context
import com.shilapi.xcertplay.KiaCenterSettings

/** Whitelist from the Humax body, HVAC and cluster-theme protocols. No arbitrary property/area/value write API. */
object KiaVehicleControls {
    private val setpointWrites = SetpointWrites(android.os.SystemClock::elapsedRealtime)

    /** One gate for manual controls and every CAF session. Never leave a delayed TX after disconnect. */
    internal class SetpointWrites(private val milliseconds: () -> Long) {
        private val inFlight = mutableSetOf<Int>()
        private val lastFinished = mutableMapOf<Int, Long>()

        fun tryWrite(area: Int, write: () -> Boolean): Boolean {
            synchronized(this) {
                val previous = lastFinished[area]
                if (area in inFlight || (previous != null && milliseconds() - previous < 700L)) return false
                inFlight.add(area)
            }
            return try {
                write()
            } finally {
                synchronized(this) {
                    inFlight.remove(area)
                    lastFinished[area] = milliseconds()
                }
            }
        }
    }

    enum class Feature(val property: Int, val areas: List<Int>, val values: List<Int>,
        val feedback: Int?, val stoppedOnly: Boolean = false, val usmSwitch: Boolean = false) {
        WINDOW(591411201, listOf(16, 64, 256, 1024), listOf(5, 6), 591409176, true),
        SUNROOF(557856773, listOf(0), listOf(1, 2), 557854754, true),
        SHADE(557856774, listOf(0), listOf(1, 2), 557854755, true),
        AC(557852690, listOf(0), listOf(1, 0), null),
        RECIRCULATION(557852689, listOf(0), listOf(1, 0), null),
        SYNC(557852677, listOf(0), listOf(2, 1), null),
        AUTO(557852688, listOf(0), listOf(1, 0), 354419978),
        TEMPERATURE(624961539, listOf(1, 4), listOf(1) + (6..26).toList() + 254, 624959489),
        FAN(557852680, listOf(0), (2..9).toList(), null),
        AIR_DIRECTION(557852681, listOf(0), (1..4).toList(), 557850629),
        STEERING_HEAT(557852695, listOf(0), listOf(0, 1), 557850658),
        // Stock HumaxClimate Utils: raw 2 shuts down both modes, followed by low/medium/high.
        SEAT_VENTILATION(624961558, listOf(1, 4), listOf(2, 3, 4, 5), 624959512),
        SEAT_HEAT(624961558, listOf(1, 4), listOf(2, 6, 7, 8), 624959512),
        DEFOG(591407123, listOf(1), listOf(1, 0), 591405064),
        AIR_CLEANING(557852693, listOf(0), listOf(1, 0), 557850630),
        WELCOME_SOUND(0x21408838, listOf(0), listOf(1, 2), 0x21408043, usmSwitch = true),
        HEADLAMP_DELAY(0x21408809, listOf(0), listOf(1, 2), 0x21408022, usmSwitch = true),
        WIPER_LIGHT_DISPLAY(0x21408839, listOf(0), listOf(1, 2), 0x21408044, usmSwitch = true),
        CLUSTER_THEME(KiaClusterTheme.TX, listOf(KiaClusterTheme.AREA), KiaClusterTheme.values.toList(), KiaClusterTheme.RX),
    }
    class Command internal constructor(val feature: Feature, val area: Int, val value: Int)
    enum class Status { SENT, UNSUPPORTED, STATIONARY_REQUIRED, FAILED }
    data class Result(val status: Status, val feedback: Int? = null)
    fun command(feature: Feature, area: Int, value: Int): Command {
        require(area in feature.areas) { "Unsupported area" }
        require(value in feature.values) { "Unsupported value" }
        return Command(feature, area, value)
    }
    fun temperature(zone: Int, celsius: Double): Command {
        require(celsius.isFinite() && celsius in 17.0..27.0 && celsius * 2 == (celsius * 2).toInt().toDouble())
        return command(Feature.TEMPERATURE, zone, ((celsius - 14) * 2).toInt())
    }
    internal fun seatLevel(mode: Feature, raw: Int): Int? =
        if (raw !in 2..8) null else mode.values.indexOf(raw).coerceAtLeast(0)

    /** Worker thread only. SENT means tool accepted it; feedback is reported separately. */
    fun execute(context: Context, command: Command): Result {
        if (!KiaCenterSettings.enabled(context) || !KiaVehiclePlatform.detected()) return Result(Status.UNSUPPORTED)
        val allowed = KiaProtocolCatalog.properties(context).filter { it.registered && it.direction == "TX" }.map { it.id }.toSet()
        if (command.feature.property !in allowed) return Result(Status.UNSUPPORTED)
        return apply(command, { p, a -> KiaVehiclePlatform.readInt(p, a) }, { p, a, v ->
            fun write() = p in allowed && KiaCenterSettings.enabled(context) && KiaVhalTool.execute("/vendor/bin/vhal_prop_set", p.toString(), a.toString(), v.toString()) != null
            if (command.feature == Feature.TEMPERATURE) setpointWrites.tryWrite(a, ::write) else write()
        }, readSpeed = { KiaVhalReader.readFloat(KiaDrivingState.SPEED) })
    }
    internal fun apply(command: Command, read: (Int, Int) -> Int?, write: (Int, Int, Int) -> Boolean,
        readSpeed: () -> Float? = { null }): Result {
        if (command.feature.stoppedOnly && !KiaDrivingState.parked(readSpeed(), read(557867011, 0),
                read(KiaDrivingState.GEAR, 0), read(KiaDrivingState.PARKING_BRAKE, 0)))
            return Result(Status.STATIONARY_REQUIRED)
        if (command.feature.usmSwitch && read(requireNotNull(command.feature.feedback), command.area) !in command.feature.values)
            return Result(Status.UNSUPPORTED)
        if (command.feature == Feature.CLUSTER_THEME && read(KiaClusterTheme.RX, command.area) !in KiaClusterTheme.values)
            return Result(Status.UNSUPPORTED)
        // A physical passenger setpoint command releases SYNC on the DL3. Route either
        // projected knob to the driver's master setpoint while the measured sync flag is on.
        val targetArea = if (command.feature == Feature.TEMPERATURE && command.area == 4 &&
            read(557850646, 0) == 1) 1 else command.area
        // AUTO uses the DATC's own sensors and blower curve. Manual fan control leaves AUTO.
        if (command.feature == Feature.FAN && read(354419978, 117) == 1 &&
            !write(Feature.AUTO.property, 0, 0)) return Result(Status.FAILED)
        if (!write(command.feature.property, targetArea, command.value)) return Result(Status.FAILED)
        val feedbackArea = when (command.feature) {
            Feature.AUTO -> 117
            Feature.TEMPERATURE, Feature.SEAT_HEAT, Feature.SEAT_VENTILATION, Feature.CLUSTER_THEME -> command.area
            else -> 0
        }
        return Result(Status.SENT, command.feature.feedback?.let { read(it, feedbackArea) })
    }
}
