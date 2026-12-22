package com.shilapi.xcertplay.airplay

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import com.shilapi.xcertplay.KiaCenterSettings
import com.shilapi.xcertplay.KiaRadio.Band
import com.shilapi.xcertplay.hud.KiaClusterTheme
import com.shilapi.xcertplay.hud.KiaDrivingState
import com.shilapi.xcertplay.hud.KiaVehicleControls
import com.shilapi.xcertplay.hud.KiaVehicleControls.Feature
import com.shilapi.xcertplay.hud.KiaVehicleControls.Result
import com.shilapi.xcertplay.hud.KiaVehicleControls.Status

/** Bench for the Redmi test handset. Only the property source is simulated. */
object KiaBenchVehicle {
    private val store by lazy { KiaBenchStore(SystemClock::elapsedRealtime) }

    fun supported(context: Context): Boolean =
        Build.DEVICE.equals("marble", true) && Build.MANUFACTURER.equals("Xiaomi", true) &&
            context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)

    internal fun state(context: Context): KiaVehicleState? {
        if (!supported(context) || !KiaCenterSettings.enabled(context)) return null
        val app = context.applicationContext
        val radio = KiaCafRadio({ store.band }, { band ->
            KiaCenterSettings.enabled(app) && store.select(band)
        }, { band, frequency ->
            KiaCenterSettings.enabled(app) && store.select(band, frequency)
        })
        return KiaVehicleState(store::read, radio, app, pairingTheme = KiaVehicleState.referenceTheme,
            source = KiaVehicleState.Source.BENCH, loadTheme = { KiaCafClusterTheme.from(app) }) { execute(app, it).status == Status.SENT }
    }

    fun execute(context: Context, command: KiaVehicleControls.Command): Result =
        if (supported(context) && KiaCenterSettings.enabled(context)) store.execute(command)
        else Result(Status.UNSUPPORTED)

    fun radioDisplay(context: Context): String? =
        if (supported(context) && KiaCenterSettings.enabled(context)) store.radioDisplay() else null
}

internal class KiaBenchStore(clock: () -> Long) {
    private val setpoints = KiaVehicleControls.SetpointWrites(clock)
    private val readings = mutableMapOf(
        (KiaClusterTheme.RX to KiaClusterTheme.AREA) to 1,
        (0x21408043 to 0) to 1, (0x21408022 to 0) to 2, (0x21408044 to 0) to 2,
        (0x25402001 to 1) to 15, (0x25402001 to 4) to 17, // Left 21.5 °C, right 22.5 °C.
        (0x21402007 to 0) to 2, // DATC in normal operation.
        (0x15400500 to 117) to 4, (0x15200505 to 117) to 1,
        (0x15200508 to 117) to 0, (0x1520050a to 117) to 0,
        (557850646 to 0) to 2, (624959512 to 1) to 2, (624959512 to 4) to 2,
        (KiaDrivingState.SPEED to 0) to 0, (KiaDrivingState.GEAR to 0) to 4,
        (291504644 to 0) to 12345, (0x11600305 to 0) to 800, (0x21402003 to 0) to 65,
    )
    @Volatile var band = Band.FM
        private set
    private val frequencies = mutableMapOf(Band.FM to 94800, Band.AM to 999)

    @Synchronized fun select(newBand: Band, frequency: Int? = null): Boolean {
        if (frequency != null) {
            if (!newBand.contains(frequency)) return false
            frequencies[newBand] = frequency
        }
        band = newBand
        return true
    }

    @Synchronized fun radioDisplay(): String {
        val khz = frequencies.getValue(band)
        return if (band == Band.FM) "FM · ${khz / 1000}.${khz % 1000 / 100} MHz" else "AM · $khz kHz"
    }

    @Synchronized fun read(property: Int, area: Int): Float? = readings[property to area]?.toFloat()

    @Synchronized fun execute(command: KiaVehicleControls.Command): Result =
        KiaVehicleControls.apply(command, { p, a -> readings[p to a] }, ::write, { read(KiaDrivingState.SPEED, 0) })

    private fun write(property: Int, area: Int, value: Int): Boolean {
        when (property) {
            Feature.TEMPERATURE.property -> return setpoints.tryWrite(area) {
                readings[0x25402001 to area] = value
                if (readings[557850646 to 0] == 1) readings[0x25402001 to 4] = value
                regulateFan()
                true
            }
            Feature.WELCOME_SOUND.property, Feature.HEADLAMP_DELAY.property, Feature.WIPER_LIGHT_DISPLAY.property ->
                readings[requireNotNull(Feature.entries.single { it.property == property }.feedback) to area] = value
            Feature.CLUSTER_THEME.property -> readings[KiaClusterTheme.RX to area] = value
            Feature.FAN.property -> readings[0x15400500 to 117] = value
            Feature.AC.property -> readings[0x15200505 to 117] = value
            Feature.RECIRCULATION.property -> readings[0x15200508 to 117] = value
            Feature.AUTO.property -> {
                readings[0x1520050a to 117] = value
                regulateFan()
            }
            Feature.SYNC.property -> {
                readings[557850646 to 0] = if (value == 2) 1 else 2
                if (value == 2) readings[0x25402001 to 4] = readings.getValue(0x25402001 to 1)
                regulateFan()
            }
            Feature.SEAT_HEAT.property -> readings[624959512 to area] = value // Heat and ventilation share this TX.
            // The bench has no mechanical feedback for body commands.
        }
        return true
    }

    /** Bench-only 22 °C reference air. Never publish this as a measured property. */
    private fun regulateFan() {
        if (readings[0x1520050a to 117] != 1) return
        val demand = listOf(1, 4).maxOf { area ->
            val raw = readings.getValue(0x25402001 to area)
            if (raw == 1 || raw == 254) 8 else 1 + kotlin.math.abs(raw - 16) / 2
        }
        readings[0x15400500 to 117] = demand.coerceIn(1, 8) + 1
    }
}
