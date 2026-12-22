package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/** Only the documented Humax/HKMC firmware gets the vendor key and appearance profile. */
object KiaVehiclePlatform {
    fun detected(): Boolean = File("/vendor/bin/vhal_prop_set").exists() &&
        (Build.MANUFACTURER.contains("humax", true) ||
            runCatching { Class.forName("android.extension.car.CarSensorManagerEx", false, KiaVehiclePlatform::class.java.classLoader) }.isSuccess)

    fun readInt(property: Int, area: Int = 0): Int? =
        if (KiaVhalReader.available()) KiaVhalReader.readInt(property, area) else null

    /** Null means unavailable/invalid; callers retain Android's normal appearance policy. */
    fun night(context: Context): Boolean? {
        if (!detected()) return null
        val preference = Settings.System.getInt(context.contentResolver,
            "android.extension.car.DISPLAY_MODE_TYPE", 0)
        return nightValue(preference, readInt(557862913), readInt(557858819))
    }

    internal fun nightValue(preference: Int, sensor: Int?, autoLight: Int?): Boolean? = when (preference) {
        1 -> false
        2 -> true
        0 -> when {
            sensor == 1 || autoLight == 2 -> true
            sensor == 0 && autoLight in listOf(0, 1) -> false
            else -> null
        }
        else -> null
    }
}

/** Bounded tool execution: a stalled HAL must never stall a session or diagnostic export. */
internal object KiaVhalTool {
    data class Result(val exitCode: Int, val output: String)
    fun run(arguments: List<String>, timeoutMillis: Long = 800): Result? {
        require(timeoutMillis in 1..5_000)
        var process: Process? = null
        return try {
            process = ProcessBuilder(arguments).redirectErrorStream(true).start()
            val input = process.inputStream
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(2048)
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            fun drain() {
                while (input.available() > 0) {
                    val count = input.read(buffer, 0, minOf(buffer.size, input.available()))
                    if (count <= 0) break
                    if (bytes.size() + count > 16_384) throw IllegalStateException("VHAL output too large")
                    bytes.write(buffer, 0, count)
                }
            }
            while (true) {
                drain()
                val code = try { process.exitValue() } catch (_: IllegalThreadStateException) { null }
                if (code != null) {
                    drain()
                    return Result(code, bytes.toString("UTF-8"))
                }
                if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted) return null
                Thread.sleep(10)
            }
            @Suppress("UNREACHABLE_CODE") null
        } catch (_: Exception) { null }
        finally { process?.destroy(); runCatching { process?.inputStream?.close() } }
    }

    fun execute(tool: String, vararg values: String): Result? {
        if (!File(tool).isFile) return null
        val args = listOf(tool) + values
        val direct = run(args)
        if (direct?.exitCode == 0) return direct
        // No user text can become shell syntax. Root is a firmware-dependent fallback only.
        val command = args.joinToString(" ") { "'" + it.replace("'", "'\\''") + "'" }
        return run(listOf("su", "-c", command))?.takeIf { it.exitCode == 0 }
    }
}
