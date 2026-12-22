package com.shilapi.xcertplay

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.shilapi.xcertplay.hud.KiaVehiclePlatform
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Read on a worker, deliver only to the same resumed screen. A denied read removes the override. */
internal class KiaNightSource(context: Context, private val changed: (Boolean?) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadScheduledExecutor { Thread(it, "kia-day-night").apply { isDaemon = true } }
    private var future: ScheduledFuture<*>? = null
    private var generation = 0
    fun start() {
        stop()
        if (!KiaVehiclePlatform.detected()) return
        val token = generation
        future = io.scheduleWithFixedDelay({
            val result = runCatching { KiaVehiclePlatform.night(app) }.getOrNull()
            main.post { if (generation == token && future != null) changed(result) }
        }, 0, 2, TimeUnit.SECONDS)
    }
    fun stop() {
        generation++
        future?.cancel(true)
        future = null
    }
    fun close() { stop(); io.shutdownNow() }
}
