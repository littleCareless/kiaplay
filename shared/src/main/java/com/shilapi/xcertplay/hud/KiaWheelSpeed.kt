package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.SystemClock
import com.shilapi.xcertplay.KiaCenterSettings
import java.io.Closeable
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleSpeedReading
import com.shilapi.xcertplay.transport.VehicleSpeedSample
import com.shilapi.xcertplay.transport.VehicleSpeedSource
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Standard PERF_VEHICLE_SPEED (m/s) and GEAR_SELECTION from the Humax sensor table. */
class KiaWheelSpeed(private val context: Context) : VehicleSpeedSource {
    private var settingListener: Closeable? = null
    private var executor: ScheduledExecutorService? = null
    private var gear: VehicleGear? = null
    private val samples = ArrayDeque<VehicleSpeedSample>()
    @Synchronized override fun start() {
        if (executor != null || !KiaCenterSettings.enabled(context)) return
        settingListener = KiaCenterSettings.onDisabled(context, ::stop)
        val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kia-wheel-speed").apply { isDaemon = true } }
        executor = worker
        worker.scheduleWithFixedDelay({
            if (!KiaCenterSettings.enabled(context)) return@scheduleWithFixedDelay
            val next = when (KiaVhalReader.readInt(KiaDrivingState.GEAR)) {
                1 -> VehicleGear.NEUTRAL
                2 -> VehicleGear.REVERSE
                4 -> VehicleGear.PARK
                8 -> VehicleGear.DRIVE
                else -> null
            }
            val speed = KiaVhalReader.readFloat(KiaDrivingState.SPEED)?.toDouble()
                ?.takeIf { it.isFinite() && abs(it) <= 100.0 }
            synchronized(this) {
                if (executor === worker) {
                    if (gear != next || speed == null) samples.clear()
                    gear = next
                    if (next != null && speed != null) {
                        if (samples.size == 12) samples.removeFirst()
                        samples.addLast(VehicleSpeedSample(SystemClock.elapsedRealtime(), abs(speed)))
                    }
                }
            }
        }, 0, 500, TimeUnit.MILLISECONDS)
    }

    @Synchronized override fun stop() {
        settingListener?.close()
        settingListener = null
        executor?.shutdownNow()
        executor = null
        samples.clear()
        gear = null
    }

    @Synchronized override fun drain(): VehicleSpeedReading? {
        if (!KiaCenterSettings.enabled(context)) return null
        val current = gear ?: return null
        val fresh = samples.filter { SystemClock.elapsedRealtime() - it.elapsedMillis <= 2000 }
        samples.clear()
        return if (fresh.isEmpty()) null else VehicleSpeedReading(current, fresh)
    }
}
